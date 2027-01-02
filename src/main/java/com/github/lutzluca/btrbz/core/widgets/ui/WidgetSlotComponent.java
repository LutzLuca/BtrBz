package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiTransform;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.ARGB;

/** Thin widget placement and chrome container over {@link UiTransform}. */
@Slf4j
public final class WidgetSlotComponent extends UiTransform {
    private static final int LOW_ALPHA_SHADOW_THRESHOLD = 0x70;
    @Getter
    @Accessors(fluent = true)
    private final WidgetId widgetId;

    @Getter
    @Accessors(fluent = true)
    private WidgetBounds localBounds;
    private int backgroundColor;
    private boolean selected;
    private boolean drawManagementOverlay;

    public WidgetSlotComponent(
        WidgetId widgetId,
        UiNode child,
        int backgroundColor,
        WidgetBounds localBounds,
        int logicalWidth,
        int logicalHeight,
        double scale,
        boolean selected,
        boolean drawManagementOverlay
    ) {
        super(child, logicalWidth, logicalHeight, scale);
        this.widgetId = widgetId;
        this.localBounds = localBounds;
        this.backgroundColor = backgroundColor;
        this.selected = selected;
        this.drawManagementOverlay = drawManagementOverlay;
        this.interactive(!drawManagementOverlay);
    }

    public boolean update(
        int backgroundColor,
        WidgetBounds localBounds,
        int logicalWidth,
        int logicalHeight,
        double scale,
        boolean selected,
        boolean drawManagementOverlay,
        boolean visible
    ) {
        boolean boundsChanged = !this.localBounds.equals(localBounds)
            || this.logicalWidth() != Math.max(1, logicalWidth)
            || this.logicalHeight() != Math.max(1, logicalHeight)
            || Double.compare(this.scale(), scale) != 0
            || this.visible() != visible;

        this.backgroundColor = backgroundColor;
        this.localBounds = localBounds;
        this.selected = selected;
        this.drawManagementOverlay = drawManagementOverlay;
        this.interactive(!drawManagementOverlay);
        this.visible(visible);
        this.setTransform(logicalWidth, logicalHeight, scale);
        return boundsChanged;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        return this.visible && this.interactive();
    }

    @Override
    public boolean onMouseScroll(double mouseX, double mouseY, double amount) {
        return this.visible && this.interactive();
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        try {
            boolean forceShadow = ARGB.alpha(this.backgroundColor) < LOW_ALPHA_SHADOW_THRESHOLD;
            TextCompat.withForcedDropShadow(forceShadow,
                () -> super.draw(graphics, mouseX, mouseY, partialTick, delta));
        } catch (RuntimeException exception) {
            log.warn("Widget {} failed while rendering", this.widgetId, exception);
        }
    }

    @Override
    protected void drawBackdrop(GuiGraphicsExtractor graphics) {
        if (ARGB.alpha(this.backgroundColor) == 0) {
            return;
        }
        UiKitSurfaces.drawBorderedRoundedRect(
            graphics,
            this.x,
            this.y,
            this.logicalWidth(),
            this.logicalHeight(),
            this.backgroundColor,
            UiTokens.colors().border(),
            WidgetChrome.CORNER_RADIUS);
    }

    @Override
    protected void drawOverlay(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (this.drawManagementOverlay && this.selected) {
            graphics.outline(this.x - 1, this.y - 1, this.width + 2, this.height + 2, UiTokens.colors().accent());
        }
    }
}
