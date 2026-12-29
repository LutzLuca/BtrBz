package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Compact flat tab bar or segmented strip styled with UiTokens. */
public final class UiKitSegmentedControl<T> extends UiNode {
    private static final int HEIGHT = 20;
    private static final int COMPACT_HEIGHT = 16;
    private static final int SEGMENT_PAD_X = 8;
    private static final int COMPACT_PAD_X = 6;
    private static final int SEGMENT_GAP = 2;

    private final List<Segment<T>> segments;
    private final Consumer<T> onSelect;
    private final Style style;
    private final boolean equalWidth;
    private final TextCompat.RetainedRow text = new TextCompat.RetainedRow();

    private T selected;
    private boolean showBaseline = true;
    private int[] starts = new int[0];
    private int[] widths = new int[0];
    private FormattedCharSequence[] labels = new FormattedCharSequence[0];
    private int cachedWidth = -1;
    private long cachedRevision = -1;
    private int hoveredIndex = -1;

    private UiKitSegmentedControl(
        List<Segment<T>> segments,
        T initial,
        Style style,
        boolean equalWidth,
        Consumer<T> onSelect
    ) {
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("Segmented control requires at least one segment");
        }
        this.segments = new ArrayList<>(segments);
        this.selected = Objects.requireNonNull(initial, "initial");
        this.style = Objects.requireNonNull(style, "style");
        this.equalWidth = equalWidth;
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        int height = style == Style.Compact ? COMPACT_HEIGHT : HEIGHT;
        this.sizing(equalWidth ? UiSizing.fill(100) : UiSizing.content(), UiSizing.fixed(height));
        this.cursor(CursorTypes.POINTING_HAND);
    }

    public static <T> UiKitSegmentedControl<T> tabs(
        List<Segment<T>> segments,
        T initial,
        Consumer<T> onSelect
    ) {
        return new UiKitSegmentedControl<>(segments, initial, Style.Tabs, false, onSelect);
    }

    public static <T> UiKitSegmentedControl<T> content(
        List<Segment<T>> segments,
        T initial,
        Consumer<T> onSelect
    ) {
        return new UiKitSegmentedControl<>(segments, initial, Style.Strip, false, onSelect);
    }

    public static <T> UiKitSegmentedControl<T> compact(
        List<Segment<T>> segments,
        T initial,
        Consumer<T> onSelect
    ) {
        return new UiKitSegmentedControl<>(segments, initial, Style.Compact, false, onSelect);
    }

    public static <T> UiKitSegmentedControl<T> fill(
        List<Segment<T>> segments,
        T initial,
        Consumer<T> onSelect
    ) {
        return new UiKitSegmentedControl<>(segments, initial, Style.Strip, true, onSelect);
    }

    public T selected() {
        return this.selected;
    }

    public void select(T value) {
        this.selected = Objects.requireNonNull(value, "value");
    }

    public void updateLabel(T value, String label) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(label, "label");
        for (int index = 0; index < this.segments.size(); index++) {
            var segment = this.segments.get(index);
            if (segment.value().equals(value)) {
                if (segment.label().equals(label)) {
                    return;
                }
                this.segments.set(index, new Segment<>(segment.value(), label, segment.tooltip()));
                this.cachedWidth = -1;
                this.invalidateLayout();
                return;
            }
        }
    }

    public UiKitSegmentedControl<T> showBaseline(boolean showBaseline) {
        this.showBaseline = showBaseline;
        return this;
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        var font = Minecraft.getInstance().font;
        int inset = this.inset();
        int padX = this.style == Style.Compact ? COMPACT_PAD_X : SEGMENT_PAD_X;
        int total = inset * 2 + Math.max(0, this.segments.size() - 1) * SEGMENT_GAP;
        for (var segment : this.segments) {
            total += font.width(segment.label()) + padX * 2;
        }
        return total;
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        return this.style == Style.Compact ? COMPACT_HEIGHT : HEIGHT;
    }

    @Override
    protected void onLayout() {
        this.cachedWidth = -1;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.ensureLayout();
        var colors = UiTokens.colors();
        boolean focused = this.isKeyboardFocused();

        if (this.style == Style.Tabs) {
            if (this.showBaseline) {
                graphics.fill(this.x, this.y + this.height - 1, this.x + this.width, this.y + this.height,
                    colors.divider());
            }
            if (focused) {
                graphics.outline(this.x, this.y, this.width, this.height, colors.focusRing());
            }
        } else if (this.style == Style.Compact) {
            if (focused) {
                graphics.outline(this.x, this.y, this.width, this.height, colors.focusRing());
            }
        } else {
            int border = focused ? colors.focusRing() : colors.border();
            UiKitSurfaces.drawBorderedRoundedRect(
                graphics, this.x, this.y, this.width, this.height,
                colors.surface(), border, UiTokens.density().controlRadius());
        }

        int nextHover = this.segmentAt(mouseX, mouseY);
        if (nextHover != this.hoveredIndex) {
            this.hoveredIndex = nextHover;
            var tip = nextHover >= 0 ? this.segments.get(nextHover).tooltip() : null;
            this.tooltip(tip == null
                ? List.<ClientTooltipComponent>of()
                : Minecraft.getInstance().font.split(tip, 220).stream()
                    .map(ClientTooltipComponent::create)
                    .toList());
        }

        var font = Minecraft.getInstance().font;
        this.text.begin();
        for (int index = 0; index < this.segments.size(); index++) {
            var segment = this.segments.get(index);
            int segX = this.x + this.starts[index];
            int segW = this.widths[index];
            boolean isSelected = segment.value().equals(this.selected);
            boolean isHovered = index == nextHover;

            if (this.style == Style.Tabs) {
                if (isHovered && !isSelected) {
                    graphics.fill(segX, this.y + 1, segX + segW, this.y + this.height - 1, colors.rowHover());
                }
                if (isSelected) {
                    graphics.fill(segX + 2, this.y + this.height - 2, segX + segW - 2, this.y + this.height,
                        colors.accent());
                }
            } else {
                int cellInset = this.style == Style.Compact ? 0 : 2;
                int cellY = this.y + cellInset;
                int cellH = Math.max(0, this.height - cellInset * 2);
                if (isSelected) {
                    UiKitSurfaces.drawBorderedRoundedRect(
                        graphics, segX, cellY, segW, cellH,
                        colors.surfaceSelected(),
                        UiTokens.withAlpha(colors.accent(), 0.62),
                        2);
                    if (cellH >= 6 && segW >= 10) {
                        graphics.fill(segX + 3, cellY + cellH - 2, segX + segW - 3, cellY + cellH - 1,
                            colors.accent());
                    }
                } else if (isHovered) {
                    UiKitSurfaces.drawRoundedRect(graphics, segX, cellY, segW, cellH, colors.rowHover(), 2);
                }
            }

            var label = this.labels[index];
            int textX = segX + (segW - font.width(label)) / 2;
            int textY = this.y + (this.height - font.lineHeight) / 2 - (this.style == Style.Tabs ? 1 : 0);
            int textColor = isSelected || isHovered ? colors.textPrimary() : colors.textSecondary();
            this.text.draw(graphics, font, label, textX, textY, textColor, false);
        }
    }

    @Override
    public boolean canFocus() {
        return true;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (InputCompat.isPrimaryClick(event)) {
            int index = this.segmentAt(event.x(), event.y());
            if (index >= 0) {
                this.activate(index);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        int current = this.selectedIndex();
        if (event.key() == InputConstants.KEY_LEFT) {
            this.activate(Math.max(0, current - 1));
            return true;
        }
        if (event.key() == InputConstants.KEY_RIGHT) {
            this.activate(Math.min(this.segments.size() - 1, current + 1));
            return true;
        }
        return false;
    }

    private int inset() {
        return this.style == Style.Strip ? 2 : 0;
    }

    private void activate(int index) {
        var value = this.segments.get(index).value();
        if (!value.equals(this.selected)) {
            this.selected = value;
            this.onSelect.accept(value);
        }
    }

    private int selectedIndex() {
        for (int index = 0; index < this.segments.size(); index++) {
            if (this.segments.get(index).value().equals(this.selected)) {
                return index;
            }
        }
        return 0;
    }

    private int segmentAt(double mouseX, double mouseY) {
        if (!this.isInBoundingBox(mouseX, mouseY)) {
            return -1;
        }
        this.ensureLayout();
        double localX = mouseX - this.x;
        for (int index = 0; index < this.segments.size(); index++) {
            if (localX >= this.starts[index] && localX < this.starts[index] + this.widths[index]) {
                return index;
            }
        }
        return -1;
    }

    private void ensureLayout() {
        long revision = TextRenderRevision.current();
        if (this.cachedWidth == this.width && this.cachedRevision == revision) {
            return;
        }
        this.cachedWidth = this.width;
        this.cachedRevision = revision;

        int count = this.segments.size();
        this.starts = new int[count];
        this.widths = new int[count];
        this.labels = new FormattedCharSequence[count];

        var font = Minecraft.getInstance().font;
        int inset = this.inset();
        int padX = this.style == Style.Compact ? COMPACT_PAD_X : SEGMENT_PAD_X;
        int usable = Math.max(0, this.width - inset * 2 - Math.max(0, count - 1) * SEGMENT_GAP);

        if (this.equalWidth) {
            int base = count > 0 ? usable / count : 0;
            int remainder = count > 0 ? usable % count : 0;
            int cursor = inset;
            for (int index = 0; index < count; index++) {
                int segW = base + (index < remainder ? 1 : 0);
                this.starts[index] = cursor;
                this.widths[index] = segW;
                this.labels[index] = UiText.ellipsize(
                    Component.literal(this.segments.get(index).label()), Math.max(0, segW - 6));
                cursor += segW + SEGMENT_GAP;
            }
            return;
        }

        for (int index = 0; index < count; index++) {
            this.widths[index] = font.width(this.segments.get(index).label());
        }
        fitSegments(this.widths, usable, padX);
        int cursor = inset;
        for (int index = 0; index < count; index++) {
            String label = this.segments.get(index).label();
            int segW = this.widths[index];
            this.starts[index] = cursor;
            this.labels[index] = UiText.ellipsize(Component.literal(label), segW);
            cursor += segW + SEGMENT_GAP;
        }
    }

    /** Shrink the padding first, then share any remaining shortage across the labels. */
    static void fitSegments(int[] widths, int available, int padding) {
        int textWidth = 0;
        for (int width : widths) {
            textWidth += width;
        }
        if (textWidth <= available) {
            int extra = Math.min(padding * 2, (available - textWidth) / widths.length);
            for (int i = 0; i < widths.length; i++) {
                widths[i] += extra;
            }
            return;
        }
        for (int i = 0; i < widths.length; i++) {
            widths[i] = (int) ((long) widths[i] * available / textWidth);
        }
    }

    private enum Style {
        Tabs,
        Strip,
        Compact
    }

    public record Segment<T>(T value, String label, @Nullable Component tooltip) {
        public static <T> Segment<T> of(T value, String label) {
            return new Segment<>(value, label, null);
        }

        public static <T> Segment<T> of(T value, String label, @Nullable Component tooltip) {
            return new Segment<>(value, label, tooltip);
        }
    }
}
