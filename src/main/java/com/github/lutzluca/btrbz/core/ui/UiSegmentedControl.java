package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.core.appearance.UiPalette;
import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.owo.ui.base.BaseUIComponent;
import io.wispforest.owo.ui.core.CursorStyle;
import io.wispforest.owo.ui.core.OwoUIGraphics;
import io.wispforest.owo.ui.core.Size;
import io.wispforest.owo.ui.core.Sizing;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Compact flat tab bar or segmented strip with in-place selection updates. */
public final class UiSegmentedControl<T> extends BaseUIComponent {
    private static final int HEIGHT = 20;
    private static final int SEGMENT_PAD_X = 8;
    private static final int SEGMENT_GAP = 2;

    private final List<Segment<T>> segments;
    private final Consumer<T> onSelect;
    private final Style style;
    private final boolean equalWidth;
    private final RetainedTextRow text = new RetainedTextRow();

    private T selected;
    private int[] starts = new int[0];
    private int[] widths = new int[0];
    private FormattedCharSequence[] labels = new FormattedCharSequence[0];
    private int cachedWidth = -1;
    private long cachedRevision = -1;
    private int hoveredIndex = -1;

    private UiSegmentedControl(
        List<Segment<T>> segments,
        T initial,
        Style style,
        boolean equalWidth,
        Consumer<T> onSelect
    ) {
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("Segmented control requires at least one segment");
        }
        this.segments = List.copyOf(segments);
        this.selected = Objects.requireNonNull(initial, "initial");
        this.style = Objects.requireNonNull(style, "style");
        this.equalWidth = equalWidth;
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.sizing(equalWidth ? Sizing.fill(100) : Sizing.content(), Sizing.fixed(HEIGHT));
        this.cursorStyle(CursorStyle.HAND);
    }

    /** Flat underline tabs for top-level section switching. */
    public static <T> UiSegmentedControl<T> tabs(
        List<Segment<T>> segments,
        T initial,
        Consumer<T> onSelect
    ) {
        return new UiSegmentedControl<>(segments, initial, Style.Tabs, false, onSelect);
    }

    /** Compact content-sized strip for short option sets such as time ranges. */
    public static <T> UiSegmentedControl<T> content(
        List<Segment<T>> segments,
        T initial,
        Consumer<T> onSelect
    ) {
        return new UiSegmentedControl<>(segments, initial, Style.Strip, false, onSelect);
    }

    /** Equal-width strip spanning its parent container. */
    public static <T> UiSegmentedControl<T> fill(
        List<Segment<T>> segments,
        T initial,
        Consumer<T> onSelect
    ) {
        return new UiSegmentedControl<>(segments, initial, Style.Strip, true, onSelect);
    }

    public T selected() {
        return this.selected;
    }

    public void select(T value) {
        this.selected = Objects.requireNonNull(value, "value");
    }

    @Override
    protected int determineHorizontalContentSize(Sizing sizing) {
        var font = Minecraft.getInstance().font;
        int inset = this.inset();
        int total = inset * 2 + Math.max(0, this.segments.size() - 1) * SEGMENT_GAP;
        for (var segment : this.segments) {
            total += font.width(segment.label()) + SEGMENT_PAD_X * 2;
        }
        return total;
    }

    @Override
    protected int determineVerticalContentSize(Sizing sizing) {
        return HEIGHT;
    }

    @Override
    public void inflate(Size space) {
        super.inflate(space);
        this.cachedWidth = -1;
    }

    @Override
    public void draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        this.ensureLayout();
        var palette = UiStyles.palette();
        boolean focused = this.focusHandler() != null && this.focusHandler().focused() == this;

        if (this.style == Style.Tabs) {
            graphics.fill(this.x, this.y + this.height - 1, this.x + this.width, this.y + this.height,
                UiPalette.alpha(palette.outline(), 0.65));
            if (focused) {
                graphics.drawRectOutline(this.x, this.y, this.width, this.height, palette.accent());
            }
        } else {
            int border = focused
                ? palette.accent()
                : UiPalette.blend(palette.surface(), palette.outline(), 0.65);
            int fill = UiPalette.blend(palette.surface(), palette.surfaceRaised(), 0.35);
            UiSurfaces.drawRoundedPanel(graphics, this.x, this.y, this.width, this.height, border, 3);
            UiSurfaces.drawRoundedPanel(graphics, this.x + 1, this.y + 1,
                Math.max(0, this.width - 2), Math.max(0, this.height - 2), fill, 2);
        }

        int nextHover = this.segmentAt(mouseX, mouseY);
        if (nextHover != this.hoveredIndex) {
            this.hoveredIndex = nextHover;
            var tip = nextHover >= 0 ? this.segments.get(nextHover).tooltip() : null;
            this.tooltip(tip == null ? List.<Component>of() : List.of(tip));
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
                    graphics.fill(segX, this.y + 1, segX + segW, this.y + this.height - 1, palette.rowHover());
                }
                if (isSelected) {
                    graphics.fill(segX + 2, this.y + this.height - 2, segX + segW - 2, this.y + this.height,
                        palette.accent());
                }
            } else {
                int cellY = this.y + 2;
                int cellH = Math.max(0, this.height - 4);
                if (isSelected) {
                    int activeFill = isHovered
                        ? UiPalette.blend(palette.surfaceRaised(), palette.textPrimary(), 0.14)
                        : UiPalette.blend(palette.surfaceRaised(), palette.textPrimary(), 0.08);
                    UiSurfaces.drawRoundedPanel(graphics, segX, cellY, segW, cellH, activeFill, 2);
                    graphics.fill(segX + 4, this.y + this.height - 2, segX + segW - 4, this.y + this.height - 1,
                        palette.accent());
                } else if (isHovered) {
                    UiSurfaces.drawRoundedPanel(graphics, segX, cellY, segW, cellH, palette.rowHover(), 2);
                }
            }

            var label = this.labels[index];
            int textX = segX + (segW - font.width(label)) / 2;
            int textY = this.y + (this.height - 8) / 2 - (this.style == Style.Tabs ? 1 : 0);
            int textColor = isSelected || isHovered ? palette.textPrimary() : palette.textSecondary();
            this.text.draw(graphics, font, label, textX, textY, textColor, false);
        }
    }

    @Override
    public boolean canFocus(FocusSource source) {
        return true;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            int index = this.segmentAt(this.x + event.x(), this.y + event.y());
            if (index >= 0) {
                this.activate(index);
                return true;
            }
        }
        return super.onMouseDown(event, doubled);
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
        return super.onKeyPress(event);
    }

    private int inset() {
        return this.style == Style.Tabs ? 0 : 2;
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

        int inset = this.inset();
        int available = Math.max(0, this.width - inset * 2 - Math.max(0, count - 1) * SEGMENT_GAP);
        var font = Minecraft.getInstance().font;
        if (this.equalWidth) {
            int base = available / count;
            int remainder = available % count;
            int cursor = inset;
            for (int index = 0; index < count; index++) {
                int w = base + (index < remainder ? 1 : 0);
                this.starts[index] = cursor;
                this.widths[index] = w;
                this.labels[index] = UiText.ellipsize(Component.literal(this.segments.get(index).label()),
                    Math.max(0, w - 6));
                cursor += w + SEGMENT_GAP;
            }
            return;
        }

        int[] natural = new int[count];
        int naturalSum = 0;
        for (int index = 0; index < count; index++) {
            natural[index] = font.width(this.segments.get(index).label()) + SEGMENT_PAD_X * 2;
            naturalSum += natural[index];
        }
        int cursor = inset;
        for (int index = 0; index < count; index++) {
            int w = naturalSum <= available || naturalSum == 0
                ? natural[index]
                : Math.max(12, natural[index] * available / naturalSum);
            this.starts[index] = cursor;
            this.widths[index] = w;
            this.labels[index] = UiText.ellipsize(Component.literal(this.segments.get(index).label()),
                Math.max(0, w - 6));
            cursor += w + SEGMENT_GAP;
        }
    }

    private enum Style {
        Tabs,
        Strip
    }

    public record Segment<T>(T value, String label, @Nullable Component tooltip) {
        public Segment {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(label, "label");
        }

        public static <T> Segment<T> of(T value, String label) {
            return new Segment<>(value, label, null);
        }

        public static <T> Segment<T> of(T value, String label, Component tooltip) {
            return new Segment<>(value, label, tooltip);
        }
    }
}
