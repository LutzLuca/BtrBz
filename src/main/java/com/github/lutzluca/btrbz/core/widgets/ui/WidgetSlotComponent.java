package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiTransform;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.layout.WidgetBounds;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import org.jetbrains.annotations.Nullable;

/** Thin widget placement and chrome container over {@link UiTransform}. */
@Slf4j
public final class WidgetSlotComponent extends UiTransform {
    @Getter
    @Accessors(fluent = true)
    private final WidgetId widgetId;

    @Getter
    @Accessors(fluent = true)
    private WidgetBounds localBounds;
    private int backgroundColor;
    private boolean selected;
    private boolean drawManagementOverlay;
    private @Nullable String managementBadge;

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
        boolean visible,
        @Nullable String managementBadge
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
        this.managementBadge = managementBadge;
        this.interactive(!drawManagementOverlay);
        this.visible(visible);
        this.setTransform(logicalWidth, logicalHeight, scale);
        return boundsChanged;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        try {
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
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
        if (!this.drawManagementOverlay) {
            return;
        }
        var colors = UiTokens.colors();
        if ("Disabled".equals(this.managementBadge)) {
            graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, 0x55090E16);
        }

        int outline = this.selected ? colors.accent() : ARGB.multiplyAlpha(colors.borderHover(), 0.9F);
        graphics.outline(this.x - 1, this.y - 1, this.width + 2, this.height + 2, outline);

        if (this.selected) {
            graphics.fill(this.x - 3, this.y - 3, this.x + 5, this.y + 5, colors.accent());
            graphics.outline(this.x - 3, this.y - 3, 8, 8, colors.panelBackground());
        }

        if (this.managementBadge != null && !this.managementBadge.isBlank()) {
            var font = Minecraft.getInstance().font;
            int badgeW = font.width(this.managementBadge) + 6;
            int badgeH = font.lineHeight + 2;
            int badgeX = this.x + this.width - badgeW - 2;
            int badgeY = Math.max(2, this.y - badgeH - 2);
            UiKitSurfaces.drawBorderedRoundedRect(
                graphics, badgeX, badgeY, badgeW, badgeH, colors.surfaceRaised(), outline, 2);
            graphics.text(font, this.managementBadge, badgeX + 3, badgeY + 1, colors.textSecondary(), false);
        }
    }
}
