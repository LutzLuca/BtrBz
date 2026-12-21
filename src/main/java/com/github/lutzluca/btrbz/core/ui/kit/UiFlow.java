package com.github.lutzluca.btrbz.core.ui.kit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Horizontal or vertical flex container supporting fixed, content, fill, expand, and child reconciliation. */
public class UiFlow extends UiNode {
    public enum Axis {
        HORIZONTAL,
        VERTICAL
    }

    private final Axis axis;
    private final List<UiNode> children = new ArrayList<>();
    private final List<UiNode> childrenView = Collections.unmodifiableList(this.children);

    private UiInsets padding = UiInsets.ZERO;
    private int gap;
    private UiAlign.Horizontal horizontalAlignment = UiAlign.Horizontal.LEFT;
    private UiAlign.Vertical verticalAlignment = UiAlign.Vertical.TOP;

    public UiFlow(Axis axis, UiSizing horizontal, UiSizing vertical) {
        this.axis = Objects.requireNonNull(axis, "axis");
        this.horizontalSizing = Objects.requireNonNull(horizontal, "horizontal");
        this.verticalSizing = Objects.requireNonNull(vertical, "vertical");
    }

    public static UiFlow vertical(UiSizing horizontal, UiSizing vertical) {
        return new UiFlow(Axis.VERTICAL, horizontal, vertical);
    }

    public static UiFlow horizontal(UiSizing horizontal, UiSizing vertical) {
        return new UiFlow(Axis.HORIZONTAL, horizontal, vertical);
    }

    public static UiFlow row(UiNode... children) {
        var row = horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(3);
        for (var child : children) {
            if (child != null) {
                row.child(child);
            }
        }
        return row;
    }

    public static UiNode spacer() {
        return horizontal(UiSizing.expand(100), UiSizing.fixed(1));
    }

    public UiFlow padding(UiInsets padding) {
        Objects.requireNonNull(padding, "padding");
        if (!this.padding.equals(padding)) {
            this.padding = padding;
            this.invalidateLayout();
        }
        return this;
    }

    public UiInsets padding() {
        return this.padding;
    }

    public UiFlow gap(int gap) {
        int safe = Math.max(0, gap);
        if (this.gap != safe) {
            this.gap = safe;
            this.invalidateLayout();
        }
        return this;
    }

    public int gap() {
        return this.gap;
    }

    public UiFlow horizontalAlignment(UiAlign.Horizontal alignment) {
        Objects.requireNonNull(alignment, "alignment");
        if (this.horizontalAlignment != alignment) {
            this.horizontalAlignment = alignment;
            this.invalidateLayout();
        }
        return this;
    }

    public UiFlow verticalAlignment(UiAlign.Vertical alignment) {
        Objects.requireNonNull(alignment, "alignment");
        if (this.verticalAlignment != alignment) {
            this.verticalAlignment = alignment;
            this.invalidateLayout();
        }
        return this;
    }

    public UiFlow alignment(UiAlign.Horizontal horizontal, UiAlign.Vertical vertical) {
        Objects.requireNonNull(horizontal, "horizontal");
        Objects.requireNonNull(vertical, "vertical");
        if (this.horizontalAlignment != horizontal || this.verticalAlignment != vertical) {
            this.horizontalAlignment = horizontal;
            this.verticalAlignment = vertical;
            this.invalidateLayout();
        }
        return this;
    }

    public UiFlow child(UiNode child) {
        Objects.requireNonNull(child, "child");
        this.children.add(child);
        this.attachChild(child);
        this.invalidateLayout();
        return this;
    }

    public UiFlow children(Collection<? extends UiNode> nodes) {
        for (var node : nodes) {
            this.child(node);
        }
        return this;
    }

    /** Reconciles children in place: skips work when identical by identity, attaches new, detaches removed. */
    public UiFlow setChildren(List<? extends UiNode> next) {
        if (sameIdentityOrder(this.children, next)) {
            return this;
        }
        for (var existing : this.children) {
            if (!containsIdentity(next, existing)) {
                this.detachChild(existing);
            }
        }
        this.children.clear();
        for (var node : next) {
            Objects.requireNonNull(node, "child");
            this.children.add(node);
            if (node.parent() != this || node.host() != this.host) {
                this.attachChild(node);
            }
        }
        this.invalidateLayout();
        return this;
    }

    public UiFlow removeChild(UiNode child) {
        if (this.children.remove(child)) {
            this.detachChild(child);
            this.invalidateLayout();
        }
        return this;
    }

    public UiFlow clearChildren() {
        if (this.children.isEmpty()) {
            return this;
        }
        for (var child : this.children) {
            this.detachChild(child);
        }
        this.children.clear();
        this.invalidateLayout();
        return this;
    }

    @Override
    public List<UiNode> children() {
        return this.childrenView;
    }

    @Override
    protected int determineContentWidth(int availableWidth) {
        int innerW = Math.max(0, availableWidth - this.padding.horizontal());
        int visibleCount = this.countVisibleChildren();
        if (visibleCount == 0) {
            return this.padding.horizontal();
        }

        if (this.axis == Axis.VERTICAL) {
            int maxW = 0;
            for (var child : this.children) {
                if (!child.visible()) {
                    continue;
                }
                var size = child.measure(UiSize.of(innerW, Integer.MAX_VALUE / 4));
                maxW = Math.max(maxW, size.width() + child.margins().horizontal());
            }
            return maxW + this.padding.horizontal();
        }

        int totalW = Math.max(0, visibleCount - 1) * this.gap;
        for (var child : this.children) {
            if (!child.visible()) {
                continue;
            }
            if (child.horizontalSizing().isExpand()) {
                totalW += child.margins().horizontal();
                continue;
            }
            var size = child.measure(UiSize.of(innerW, Integer.MAX_VALUE / 4));
            totalW += size.width() + child.margins().horizontal();
        }
        return totalW + this.padding.horizontal();
    }

    @Override
    protected int determineContentHeight(int resolvedWidth, int availableHeight) {
        int innerW = Math.max(0, resolvedWidth - this.padding.horizontal());
        int innerH = Math.max(0, availableHeight - this.padding.vertical());
        int visibleCount = this.countVisibleChildren();
        if (visibleCount == 0) {
            return this.padding.vertical();
        }

        if (this.axis == Axis.VERTICAL) {
            int totalH = Math.max(0, visibleCount - 1) * this.gap;
            for (var child : this.children) {
                if (!child.visible()) {
                    continue;
                }
                if (child.verticalSizing().isExpand()) {
                    totalH += child.margins().vertical();
                    continue;
                }
                var size = child.measure(UiSize.of(innerW, innerH));
                totalH += size.height() + child.margins().vertical();
            }
            return totalH + this.padding.vertical();
        }

        var active = this.visibleChildren();
        var row = this.measureRow(active, innerW, innerH);
        int maxH = 0;
        for (int i = 0; i < active.size(); i++) {
            maxH = Math.max(maxH, row.heights()[i] + active.get(i).margins().vertical());
        }
        return maxH + this.padding.vertical();
    }

    @Override
    protected void onLayout() {
        int innerW = Math.max(0, this.width - this.padding.horizontal());
        int innerH = Math.max(0, this.height - this.padding.vertical());
        var active = this.visibleChildren();
        int count = active.size();
        if (count == 0) {
            return;
        }

        int totalGaps = Math.max(0, count - 1) * this.gap;

        if (this.axis == Axis.VERTICAL) {
            int[] widths = new int[count];
            int[] heights = new int[count];
            int usedMain = totalGaps;
            int totalWeight = 0;
            int lastExpand = -1;

            for (int i = 0; i < count; i++) {
                var child = active.get(i);
                if (child.verticalSizing().isExpand()) {
                    totalWeight += child.verticalSizing().value();
                    usedMain += child.margins().vertical();
                    lastExpand = i;
                } else {
                    var size = child.measure(UiSize.of(innerW, innerH));
                    widths[i] = size.width();
                    heights[i] = size.height();
                    usedMain += size.height() + child.margins().vertical();
                }
            }

            int remaining = Math.max(0, innerH - usedMain);
            int distributed = 0;
            for (int i = 0; i < count; i++) {
                var child = active.get(i);
                if (!child.verticalSizing().isExpand()) {
                    continue;
                }
                int share = i == lastExpand
                    ? Math.max(0, remaining - distributed)
                    : (int) ((long) remaining * child.verticalSizing().value() / totalWeight);
                distributed += share;
                int childW = child.resolveWidth(Math.max(0, innerW - child.margins().horizontal()), share);
                widths[i] = childW;
                heights[i] = share;
            }

            int contentH = totalGaps;
            for (int i = 0; i < count; i++) {
                contentH += heights[i] + active.get(i).margins().vertical();
            }

            int cursorY = this.y + this.padding.top() + this.verticalAlignment.align(innerH, contentH);
            for (int i = 0; i < count; i++) {
                var child = active.get(i);
                var m = child.margins();
                int childX = this.x + this.padding.left()
                    + this.horizontalAlignment.align(innerW, widths[i] + m.horizontal()) + m.left();
                child.layout(childX, cursorY + m.top(), widths[i], heights[i]);
                cursorY += heights[i] + m.vertical() + this.gap;
            }
            return;
        }

        var row = this.measureRow(active, innerW, innerH);
        int contentW = totalGaps;
        for (int i = 0; i < count; i++) {
            contentW += row.widths()[i] + active.get(i).margins().horizontal();
        }

        int cursorX = this.x + this.padding.left() + this.horizontalAlignment.align(innerW, contentW);
        for (int i = 0; i < count; i++) {
            var child = active.get(i);
            var m = child.margins();
            int childY = this.y + this.padding.top()
                + this.verticalAlignment.align(innerH, row.heights()[i] + m.vertical()) + m.top();
            child.layout(cursorX + m.left(), childY, row.widths()[i], row.heights()[i]);
            cursorX += row.widths()[i] + m.horizontal() + this.gap;
        }
    }

    private record Row(int[] widths, int[] heights) {}

    private Row measureRow(List<UiNode> active, int innerW, int innerH) {
        int count = active.size();
        int[] widths = new int[count];
        int[] heights = new int[count];
        int usedMain = (count - 1) * this.gap;
        int totalWeight = 0;
        int lastExpand = -1;

        for (int i = 0; i < count; i++) {
            var child = active.get(i);
            if (child.horizontalSizing().isExpand()) {
                totalWeight += child.horizontalSizing().value();
                usedMain += child.margins().horizontal();
                lastExpand = i;
            } else {
                var size = child.measure(UiSize.of(innerW, innerH));
                widths[i] = size.width();
                heights[i] = size.height();
                usedMain += size.width() + child.margins().horizontal();
            }
        }

        int remaining = Math.max(0, innerW - usedMain);
        int distributed = 0;
        for (int i = 0; i < count; i++) {
            var child = active.get(i);
            if (!child.horizontalSizing().isExpand()) {
                continue;
            }
            int share = i == lastExpand
                ? Math.max(0, remaining - distributed)
                : (int) ((long) remaining * child.horizontalSizing().value() / totalWeight);
            distributed += share;
            int childH = child.resolveHeight(share, Math.max(0, innerH - child.margins().vertical()));
            widths[i] = share;
            heights[i] = childH;
        }

        return new Row(widths, heights);
    }

    boolean isVertical() {
        return this.axis == Axis.VERTICAL;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        for (int i = 0, size = this.children.size(); i < size; i++) {
            var child = this.children.get(i);
            if (child.visible()) {
                child.draw(graphics, mouseX, mouseY, partialTick, delta);
            }
        }
    }

    void drawVisibleVerticalRange(
        GuiGraphicsExtractor graphics,
        int mouseX,
        int mouseY,
        float partialTick,
        float delta,
        int clipTop,
        int clipBottom
    ) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        for (int i = 0, size = this.children.size(); i < size; i++) {
            var child = this.children.get(i);
            if (!child.visible()) {
                continue;
            }
            int childTop = child.y();
            int childBottom = childTop + child.height();
            if (childBottom <= clipTop) {
                continue;
            }
            if (childTop >= clipBottom) {
                break;
            }
            child.draw(graphics, mouseX, mouseY, partialTick, delta);
        }
    }

    private int countVisibleChildren() {
        int count = 0;
        for (var child : this.children) {
            if (child.visible()) {
                count++;
            }
        }
        return count;
    }

    private List<UiNode> visibleChildren() {
        var list = new ArrayList<UiNode>(this.children.size());
        for (var child : this.children) {
            if (child.visible()) {
                list.add(child);
            }
        }
        return list;
    }

    private static boolean sameIdentityOrder(List<UiNode> current, List<? extends UiNode> next) {
        if (current.size() != next.size()) {
            return false;
        }
        for (int i = 0; i < current.size(); i++) {
            if (current.get(i) != next.get(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsIdentity(List<? extends UiNode> list, UiNode target) {
        for (var node : list) {
            if (node == target) {
                return true;
            }
        }
        return false;
    }
}
