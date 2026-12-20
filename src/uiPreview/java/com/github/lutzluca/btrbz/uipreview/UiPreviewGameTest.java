package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponentInitializers;

/** Batch Fabric client GameTest runner over UiStoryRegistry. */
@Slf4j
public final class UiPreviewGameTest implements FabricClientGameTest {
    private static final int DEFAULT_WINDOW_WIDTH = 1600;
    private static final int DEFAULT_WINDOW_HEIGHT = 1000;

    @Override
    public void runTest(ClientGameTestContext context) {
        String filter = System.getProperty("uiPreview.filter", "");
        int scale = Math.clamp(Integer.parseInt(System.getProperty("uiPreview.scale", "2")), 1, 8);
        int windowWidth = Math.clamp(
            Integer.parseInt(System.getProperty("uiPreview.width", String.valueOf(DEFAULT_WINDOW_WIDTH))),
            320,
            3840);
        int windowHeight = Math.clamp(
            Integer.parseInt(System.getProperty("uiPreview.height", String.valueOf(DEFAULT_WINDOW_HEIGHT))),
            240,
            2160);
        Path outputDir = Path.of(System.getProperty("uiPreview.output", "build/ui-preview"));

        context.waitFor(_ -> GameUtils.screen() != null && !hasOverlay());

        // Client-only GameTests have no server to bind vanilla item component defaults.
        var pending = PreviewRegistries.buildPendingComponents();
        context.runOnClient(_ -> pending.forEach(DataComponentInitializers.PendingComponents::apply));
        context.getInput().resizeWindow(windowWidth, windowHeight);

        var stories = context.computeOnClient(_ -> UiStoryRegistry.filter(UiStoryRegistry.all(), filter));
        if (stories.isEmpty()) {
            throw new IllegalArgumentException("No UI stories matched filter: '" + filter + "'");
        }

        try {
            Files.createDirectories(outputDir);
        } catch (IOException err) {
            throw new IllegalStateException("Could not create preview output directory: " + outputDir, err);
        }

        log.info("Rendering {} UI preview stories ({}x{}, scale={}) to {}",
            stories.size(), windowWidth, windowHeight, scale, outputDir);

        int originalScale = context.computeOnClient(client -> client.options.guiScale().get());
        var entries = new ArrayList<StoryImages.Entry>();
        try {
            for (var story : stories) {
                entries.add(this.renderStory(context, story, scale, outputDir));
            }
        } finally {
            context.setScreen(() -> null);
            context.runOnClient(client -> {
                if (client.options.guiScale().get() != originalScale) {
                    client.options.guiScale().set(originalScale);
                    client.resizeGui();
                }
            });
        }

        try {
            var sheet = StoryImages.writeContactSheet(outputDir.resolve("contact-sheet.png"), entries);
            var index = new StringBuilder();
            index.append("window=").append(windowWidth).append('x').append(windowHeight)
                .append(" scale=").append(scale).append('\n');
            for (var entry : entries) {
                index.append(entry.label()).append('\t').append(entry.imagePath().toAbsolutePath()).append('\n');
            }
            Files.writeString(outputDir.resolve("index.txt"), index.toString());
            log.info("UI preview contact sheet ready: {}", sheet.toAbsolutePath());
        } catch (IOException err) {
            throw new IllegalStateException("Failed to write contact sheet", err);
        }
    }

    private StoryImages.Entry renderStory(
        ClientGameTestContext context,
        UiStory story,
        int scale,
        Path outputDir
    ) {
        var prepared = context.computeOnClient(client -> {
            var backup = UiStoryRegistry.applyPreviewConfig(true);
            client.options.guiScale().set(scale);
            client.resizeGui();
            return new PreparedStory(story.factory().apply(null), backup);
        });
        var surface = prepared.surface();

        try {
            context.setScreen(surface::screen);
            context.getInput().setCursorPos(-1000, -1000);
            context.waitTick();
            context.runOnClient(_ -> surface.afterTick());
            context.waitTicks(4);

            Path frameDir = outputDir.resolve("frames");
            Files.createDirectories(frameDir);

            Path acceptedAttempt = null;
            boolean ready = false;
            for (int attempt = 0; attempt < 4 && !ready; attempt++) {
                this.assertActiveScreen(context, story, surface);
                var options = TestScreenshotOptions.of(story.fileSlug() + ".tmp-" + attempt)
                    .disableCounterPrefix()
                    .withDeltaTicks(0)
                    .withDestinationDir(frameDir);
                Path attemptPng = context.takeScreenshot(options);
                ready = context.computeOnClient(_ -> {
                    this.verifyExpectedScreen(story, surface);
                    return surface.ready();
                });
                if (ready) {
                    acceptedAttempt = attemptPng;
                } else {
                    Files.deleteIfExists(attemptPng);
                    context.waitTick();
                }
            }
            if (!ready || acceptedAttempt == null) {
                throw new IllegalStateException("Story did not settle: " + story.id());
            }

            Path finalFrame = frameDir.resolve(story.fileSlug() + ".png");
            Files.move(acceptedAttempt, finalFrame, StandardCopyOption.REPLACE_EXISTING);

            var meta = context.computeOnClient(client -> new CaptureMeta(
                surface.bounds(),
                client.getWindow().getGuiScale()));

            Path cropped = outputDir.resolve(story.fileSlug() + ".png");
            StoryImages.crop(finalFrame, cropped, meta.bounds(), meta.guiScale(), story.id());
            return new StoryImages.Entry(story.id(), cropped);
        } catch (IOException err) {
            throw new IllegalStateException("Failed to save capture for " + story.id(), err);
        } finally {
            context.runOnClient(_ -> {
                surface.close();
                UiStoryRegistry.restoreConfig(prepared.backup());
            });
        }
    }

    private void assertActiveScreen(ClientGameTestContext context, UiStory story, UiStory.Surface surface) {
        context.runOnClient(_ -> this.verifyExpectedScreen(story, surface));
    }

    private void verifyExpectedScreen(UiStory story, UiStory.Surface surface) {
        var current = GameUtils.screen();
        if (current != surface.screen()) {
            String actual = current == null ? "null" : current.getClass().getSimpleName();
            throw new IllegalStateException(
                "Story " + story.id() + " expected screen "
                    + surface.screen().getClass().getSimpleName() + " but found " + actual);
        }
    }

    private static boolean hasOverlay() {
        return Minecraft.getInstance().gui.overlay() != null;
    }

    private record PreparedStory(UiStory.Surface surface, UiStoryRegistry.ConfigBackup backup) {}

    private record CaptureMeta(WidgetBounds bounds, double guiScale) {}
}
