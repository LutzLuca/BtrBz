package com.github.lutzluca.btrbz.core.widgets.runtime;

import com.github.lutzluca.btrbz.core.widgets.WidgetRuntime;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetEditor;
import com.github.lutzluca.btrbz.core.widgets.manager.WidgetManagerLauncher;
import com.github.lutzluca.btrbz.mixin.AbstractContainerScreenAccessor;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.jetbrains.annotations.Nullable;

/** Per-screen coordinator for runtime widgets, launcher button, and in-place editor lifecycle. */
public final class WidgetScreenController {
    private final WidgetRuntime runtime;

    private @Nullable WidgetHost host;
    private @Nullable WidgetManagerLauncher launcher;
    private @Nullable WidgetEditor editor;

    public WidgetScreenController(WidgetRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    public boolean isEditing() {
        return this.editor != null && this.editor.isOpen();
    }

    public boolean containsPoint(double mouseX, double mouseY) {
        return this.host != null && this.host.containsPoint(mouseX, mouseY);
    }

    public void openInPlaceEditor(Screen screen) {
        this.runtime.openInPlaceEditor(this.ensureEditor(), screen);
    }

    public void closeEditorIfOpen() {
        if (this.isEditing()) {
            this.editor.close();
        }
    }

    public void dispose() {
        if (this.editor != null) {
            this.editor.dispose();
        }
        if (this.host != null) {
            this.host.dispose();
        }
        if (this.launcher != null) {
            this.launcher.dispose();
        }
    }

    public void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, Screen screen) {
        var canvas = currentCanvas();
        if (this.isEditing()) {
            WidgetBounds containerBounds = screen instanceof AbstractContainerScreenAccessor accessor
                ? new WidgetBounds(
                    accessor.getLeftPos(),
                    accessor.getTopPos(),
                    accessor.getImageWidth(),
                    accessor.getImageHeight())
                : null;
            this.editor.setContainerGuideBounds(containerBounds);
            var results = this.ensureHost().render(
                graphics, mouseX, mouseY, delta,
                canvas,
                this.editor.hostOptions(), GameUtils.screen());
            this.editor.renderOverlay(graphics, mouseX, mouseY, delta, canvas, results, 8);
            return;
        }

        this.ensureHost().render(
            graphics, mouseX, mouseY, delta,
            canvas,
            WidgetHostOptions.runtime(true), GameUtils.screen());

        this.ensureLauncher().render(graphics, mouseX, mouseY, delta, canvas, screen);
    }

    public boolean keyPressed(KeyEvent event, boolean runtimeActive) {
        if (this.isEditing()) {
            this.editor.keyPressed(event);
            return true;
        }
        return runtimeActive && this.ensureHost().keyPressed(event);
    }

    public boolean keyReleased(KeyEvent event) {
        if (!this.isEditing()) {
            return false;
        }
        this.editor.keyReleased(event);
        return true;
    }

    public boolean charTyped(CharacterEvent event) {
        if (!this.isEditing()) {
            return false;
        }
        this.editor.charTyped(event);
        return true;
    }

    public boolean mouseScrolled(
        double mouseX,
        double mouseY,
        double horizontalAmount,
        double verticalAmount,
        boolean runtimeActive
    ) {
        if (this.isEditing()) {
            this.editor.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
            return true;
        }
        return runtimeActive && this.ensureHost().mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    public boolean mouseClicked(MouseButtonEvent event, boolean doubled, boolean runtimeActive) {
        if (this.isEditing()) {
            this.editor.mouseClicked(event, doubled);
            return true;
        }
        if (!runtimeActive) {
            return false;
        }
        return this.ensureLauncher().mouseClicked(event)
            || this.ensureHost().mouseClicked(event, doubled);
    }

    public boolean handleEditorRelease(MouseButtonEvent event) {
        return this.editor != null && this.editor.mouseReleased(event);
    }

    public boolean mouseReleased(MouseButtonEvent event, Screen screen, boolean runtimeActive) {
        if (this.handleEditorRelease(event)) {
            return true;
        }
        if (!runtimeActive) {
            if (this.host != null) {
                this.host.cancelPlacementDrag();
                return this.host.mouseReleased(event);
            }
            return false;
        }
        var canvas = currentCanvas();
        return this.ensureLauncher().mouseReleased(event, canvas, screen)
            || this.ensureHost().mouseReleased(event);
    }

    public boolean mouseDragged(
        MouseButtonEvent event,
        double deltaX,
        double deltaY,
        boolean runtimeActive
    ) {
        if (this.isEditing()) {
            this.editor.mouseDragged(event, deltaX, deltaY);
            return true;
        }
        if (!runtimeActive) {
            return this.host != null && this.host.cancelPlacementDrag();
        }
        var canvas = currentCanvas();
        return this.ensureLauncher().mouseDragged(event, canvas)
            || this.ensureHost().mouseDragged(event, deltaX, deltaY);
    }

    private WidgetHost ensureHost() {
        if (this.host == null) {
            this.host = this.runtime.createScreenHost();
        }
        return this.host;
    }

    private WidgetManagerLauncher ensureLauncher() {
        if (this.launcher == null) {
            this.launcher = this.runtime.createManagerLauncher();
        }
        return this.launcher;
    }

    private WidgetEditor ensureEditor() {
        if (this.editor == null) {
            this.editor = this.runtime.createInPlaceEditor();
        }
        return this.editor;
    }

    private static WidgetCanvas currentCanvas() {
        var window = Minecraft.getInstance().getWindow();
        return new WidgetCanvas(0, 0, window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }
}
