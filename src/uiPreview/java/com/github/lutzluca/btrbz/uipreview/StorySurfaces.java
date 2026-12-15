package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.core.ui.UiButton;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiHost;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiScreen;
import com.github.lutzluca.btrbz.core.ui.kit.UiScrollView;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetsConfig;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetCanvas;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetPlacement;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHost;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetHostOptions;
import com.github.lutzluca.btrbz.core.widgets.runtime.WidgetRenderResult;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.owo.ui.base.BaseOwoScreen;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.ParentUIComponent;
import io.wispforest.owo.ui.core.UIComponent;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Surface implementations for widgets, widget settings panels, and full native screens. */
final class StorySurfaces {
    static final int BACKDROP = 0xFF151C26;

    private StorySurfaces() {}

    static UiStory.Surface widget(
        WidgetDefinition<?, ?, ?> definition,
        FeatureRuntime features,
        @Nullable Screen parent
    ) {
        return new WidgetSurfaceScreen(definition, features, parent);
    }

    static UiStory.Surface scene(
        String title,
        List<WidgetDefinition<?, ?, ?>> widgets,
        Map<WidgetId, String> profileOverrides,
        boolean showContainerGuide,
        FeatureRuntime features,
        @Nullable Screen parent
    ) {
        return new SceneSurfaceScreen(title, widgets, profileOverrides, showContainerGuide, features, parent);
    }

    static void drawContainerGuide(GuiGraphicsExtractor graphics, int canvasX, int canvasY, int width, int height) {
        int boxW = Math.min(176, Math.max(0, width - 24));
        int boxH = Math.min(222, Math.max(0, height - 24));
        if (boxW < 80 || boxH < 80) {
            return;
        }
        int left = canvasX + (width - boxW) / 2;
        int top = canvasY + (height - boxH) / 2;
        int fill = (UiTokens.colors().surface() & 0xFFFFFF) | 0x48000000;
        int border = (UiTokens.colors().border() & 0xFFFFFF) | 0x80000000;
        graphics.fill(left, top, left + boxW, top + boxH, fill);
        graphics.outline(left, top, boxW, boxH, border);
    }

    static UiStory.Surface settings(WidgetDefinition<?, ?, ?> definition, @Nullable Screen parent) {
        return new SettingsSurfaceScreen(definition, parent);
    }

    static UiStory.Surface nativeScreen(Supplier<Screen> factory, Consumer<Screen> pose) {
        return new NativeSurface(factory.get(), pose);
    }

    static void pressButton(Screen screen, String label) {
        if (screen instanceof UiScreen uiScreen && uiScreen.uiHost() != null) {
            if (pressInUiTree(uiScreen.uiHost().root(), label)) {
                uiScreen.uiHost().ensureLayout();
                return;
            }
            throw new IllegalArgumentException("Missing UI button: " + label);
        }
        var root = owoRoot(screen);
        if (root == null || !pressInTree(root, label)) {
            throw new IllegalArgumentException("Missing UI button: " + label);
        }
        root.update(0, -1000, -1000);
    }

    private static boolean pressInUiTree(UiNode node, String label) {
        if (node instanceof UiKitButton button) {
            String text = button.message().getString();
            if (text.equals(label) || text.startsWith(label + " (")) {
                button.onKeyPress(new KeyEvent(InputConstants.KEY_RETURN, 0, 0));
                return true;
            }
        }
        for (var child : List.copyOf(node.children())) {
            if (pressInUiTree(child, label)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable UIComponent owoRoot(Screen screen) {
        return screen.getFocused() instanceof OwoUIAdapter<?> adapter ? adapter.rootComponent : null;
    }

    private static boolean pressInTree(UIComponent component, String label) {
        if (component instanceof UiButton button) {
            String text = button.getMessage().getString();
            if (text.equals(label) || text.startsWith(label + " (")) {
                button.onKeyPress(new KeyEvent(InputConstants.KEY_RETURN, 0, 0));
                return true;
            }
        }
        if (component instanceof ParentUIComponent parent) {
            for (var child : List.copyOf(parent.children())) {
                if (pressInTree(child, label)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final class WidgetSurfaceScreen extends Screen implements UiStory.Surface {
        private final @Nullable Screen parent;
        private final WidgetStateStore state;
        private final WidgetHost host;
        private final WidgetHostOptions options;
        private List<WidgetRenderResult> results = List.of();
        private boolean centered;
        private int frames;

        private WidgetSurfaceScreen(
            WidgetDefinition<?, ?, ?> definition,
            FeatureRuntime features,
            @Nullable Screen parent
        ) {
            super(Component.literal(definition.getDisplayName()));
            this.parent = parent;
            this.state = WidgetStateStore.isolated(new WidgetsConfig());
            this.host = WidgetHost.preview(List.of(definition), this.state, features);
            this.options = new WidgetHostOptions(null, false, false, Set.of(definition.getId()), Map.of());
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(0, 0, this.width, this.height, BACKDROP);
            var canvas = new WidgetCanvas(0, 0, this.width, this.height);
            this.results = this.host.render(graphics, mouseX, mouseY, partialTick, canvas, this.options, this);
            if (!this.centered && this.results.size() == 1) {
                var result = this.results.getFirst();
                this.state.setPlacement(
                    result.definition(),
                    result.placementProfile(),
                    WidgetPlacement.fromAbsolute(
                        (this.width - result.bounds().width()) / 2,
                        (this.height - result.bounds().height()) / 2,
                        this.width, this.height,
                        result.bounds().width(), result.bounds().height()),
                    false);
                this.centered = true;
                this.frames = 0;
                return;
            }
            this.frames++;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
            return this.host.mouseClicked(click, doubled) || super.mouseClicked(click, doubled);
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent click) {
            return this.host.mouseReleased(click) || super.mouseReleased(click);
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
            return this.host.mouseDragged(click, deltaX, deltaY) || super.mouseDragged(click, deltaX, deltaY);
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
            return this.host.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
                || super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
        }

        @Override
        public void onClose() {
            GameUtils.setScreen(this.parent);
        }

        @Override
        public void removed() {
            this.host.dispose();
        }

        @Override
        public Screen screen() {
            return this;
        }

        @Override
        public boolean ready() {
            return this.centered && this.frames >= 2 && !this.results.isEmpty();
        }

        @Override
        public WidgetBounds bounds() {
            if (this.results.isEmpty()) {
                return new WidgetBounds(0, 0, Math.max(1, this.width), Math.max(1, this.height));
            }
            return this.results.getFirst().bounds();
        }
    }

    private static final class SceneSurfaceScreen extends Screen implements UiStory.Surface {
        private final @Nullable Screen parent;
        private final boolean showContainerGuide;
        private final WidgetHost host;
        private final WidgetHostOptions options;
        private List<WidgetRenderResult> results = List.of();
        private int frames;

        private SceneSurfaceScreen(
            String title,
            List<WidgetDefinition<?, ?, ?>> widgets,
            Map<WidgetId, String> profileOverrides,
            boolean showContainerGuide,
            FeatureRuntime features,
            @Nullable Screen parent
        ) {
            super(Component.literal(title));
            this.parent = parent;
            this.showContainerGuide = showContainerGuide;
            var state = WidgetStateStore.isolated(new WidgetsConfig());
            this.host = WidgetHost.preview(widgets, state, features);
            var ids = widgets.stream().map(WidgetDefinition::getId).collect(Collectors.toSet());
            this.options = new WidgetHostOptions(null, false, false, ids, profileOverrides);
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(0, 0, this.width, this.height, BACKDROP);
            if (this.showContainerGuide) {
                drawContainerGuide(graphics, 0, 0, this.width, this.height);
            }
            var canvas = new WidgetCanvas(0, 0, this.width, this.height);
            this.results = this.host.render(graphics, mouseX, mouseY, partialTick, canvas, this.options, this);
            this.frames++;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
            return this.host.mouseClicked(click, doubled) || super.mouseClicked(click, doubled);
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent click) {
            return this.host.mouseReleased(click) || super.mouseReleased(click);
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
            return this.host.mouseDragged(click, deltaX, deltaY) || super.mouseDragged(click, deltaX, deltaY);
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
            return this.host.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
                || super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
        }

        @Override
        public void onClose() {
            GameUtils.setScreen(this.parent);
        }

        @Override
        public void removed() {
            this.host.dispose();
        }

        @Override
        public Screen screen() {
            return this;
        }

        @Override
        public boolean ready() {
            return this.frames >= 2 && !this.results.isEmpty();
        }

        @Override
        public WidgetBounds bounds() {
            if (this.results.isEmpty()) {
                return new WidgetBounds(0, 0, Math.max(1, this.width), Math.max(1, this.height));
            }
            int left = Integer.MAX_VALUE;
            int top = Integer.MAX_VALUE;
            int right = Integer.MIN_VALUE;
            int bottom = Integer.MIN_VALUE;
            for (var result : this.results) {
                var b = result.bounds();
                left = Math.min(left, b.x());
                top = Math.min(top, b.y());
                right = Math.max(right, b.x() + b.width());
                bottom = Math.max(bottom, b.y() + b.height());
            }
            if (this.showContainerGuide) {
                int boxW = Math.min(176, Math.max(0, this.width - 24));
                int boxH = Math.min(222, Math.max(0, this.height - 24));
                if (boxW >= 80 && boxH >= 80) {
                    int guideLeft = (this.width - boxW) / 2;
                    int guideTop = (this.height - boxH) / 2;
                    left = Math.min(left, guideLeft);
                    top = Math.min(top, guideTop);
                    right = Math.max(right, guideLeft + boxW);
                    bottom = Math.max(bottom, guideTop + boxH);
                }
            }
            return new WidgetBounds(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
        }
    }

    private static final class SettingsSurfaceScreen extends Screen implements UiStory.Surface {
        private final WidgetDefinition<?, ?, ?> definition;
        private final @Nullable Screen parent;
        private @Nullable UiHost<UiFlow> host;
        private WidgetBounds bounds = new WidgetBounds(0, 0, 1, 1);
        private int frames;

        private SettingsSurfaceScreen(WidgetDefinition<?, ?, ?> definition, @Nullable Screen parent) {
            super(Component.literal(definition.getDisplayName() + " Settings"));
            this.definition = definition;
            this.parent = parent;
        }

        @Override
        protected void init() {
            if (this.host != null) {
                this.host.dispose();
            }
            int panelWidth = Math.min(360, Math.max(120, this.width - 32));
            int maxHeight = Math.max(100, this.height - 32);

            var root = UiFlow.vertical(UiSizing.fill(100), UiSizing.fill(100))
                .padding(UiInsets.of(12))
                .gap(8);
            root.surface(UiKitSurfaces.defaultPanel());

            var title = new UiLabel(
                Component.literal(this.definition.getDisplayName()).withStyle(UiStyles.heading()),
                UiTokens.colors().textPrimary());
            root.child(title);
            var panel = this.definition.settingsPanel(() -> {});
            var content = panel == null
                ? new UiLabel(Component.literal("No content settings"), UiTokens.colors().textSecondary()) : panel;
            root.child(new UiScrollView(UiSizing.fill(100), UiSizing.expand(100), content));

            int innerWidth = Math.max(80, panelWidth - 24);
            int titleHeight = title.measure(UiSize.of(innerWidth, maxHeight)).height();
            int contentHeight = content.measure(UiSize.of(innerWidth, Integer.MAX_VALUE / 4)).height();
            int fittedHeight = Math.min(maxHeight, 32 + titleHeight + contentHeight);
            this.bounds = new WidgetBounds(
                (this.width - panelWidth) / 2, (this.height - fittedHeight) / 2, panelWidth, fittedHeight);

            this.host = new UiHost<>(root, this.bounds.x(), this.bounds.y(), panelWidth, fittedHeight);
            this.host.ensureLayout();
            this.frames = 0;
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(0, 0, this.width, this.height, BACKDROP);
            if (this.host != null) {
                this.host.render(graphics, mouseX, mouseY, partialTick);
                this.host.renderTooltip(graphics, mouseX, mouseY);
            }
            this.frames++;
        }

        @Override
        public void onClose() {
            GameUtils.setScreen(this.parent);
        }

        @Override
        public void removed() {
            if (this.host != null) {
                this.host.dispose();
                this.host = null;
            }
        }

        @Override
        public Screen screen() {
            return this;
        }

        @Override
        public boolean ready() {
            return this.host != null && this.frames >= 2;
        }

        @Override
        public WidgetBounds bounds() {
            return this.bounds;
        }
    }

    private static final class NativeSurface implements UiStory.Surface {
        private final Consumer<Screen> pose;
        private Screen target;
        private boolean posed;
        private int ticks;

        private NativeSurface(Screen target, Consumer<Screen> pose) {
            this.target = target;
            this.pose = pose;
        }

        @Override
        public Screen screen() {
            return this.target;
        }

        @Override
        public void afterTick() {
            this.ticks++;
            if (!this.posed) {
                this.pose.accept(this.target);
                var current = GameUtils.screen();
                if (current != null && current != this.target) {
                    this.target = current;
                }
                this.posed = true;
            }
        }

        @Override
        public boolean ready() {
            if (!this.posed) {
                return false;
            }
            if (this.target instanceof BaseOwoScreen<?>) {
                return this.target.getFocused() != null;
            }
            return true;
        }

        @Override
        public WidgetBounds bounds() {
            if (this.target instanceof UiScreen uiScreen && uiScreen.uiHost() != null) {
                var root = uiScreen.uiHost().root();
                if (!root.children().isEmpty()) {
                    var first = root.children().getFirst();
                    if (first.width() > 0 && first.height() > 0
                        && (first.width() < this.target.width || first.height() < this.target.height)) {
                        return new WidgetBounds(first.x(), first.y(), first.width(), first.height());
                    }
                }
            }
            var root = owoRoot(this.target);
            if (root instanceof ParentUIComponent parent && !parent.children().isEmpty()) {
                var first = parent.children().getFirst();
                if (first.width() > 0 && first.height() > 0
                    && (first.width() < this.target.width || first.height() < this.target.height)) {
                    return new WidgetBounds(first.x(), first.y(), first.width(), first.height());
                }
            }
            return new WidgetBounds(0, 0, Math.max(1, this.target.width), Math.max(1, this.target.height));
        }

        @Override
        public void close() {
            if (this.target instanceof BaseOwoScreen<?> owo) {
                owo.dispose();
            }
        }
    }
}
