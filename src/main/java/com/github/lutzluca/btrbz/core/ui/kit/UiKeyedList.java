package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.RetainedRows;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Reusable keyed vertical scroll list with optional hold-to-drag reordering, edge auto-scroll,
 * and insertion indicator.
 */
public final class UiKeyedList<K, T, R extends UiNode> extends UiNode {
    static final long DRAG_HOLD_NANOS = 120_000_000L;
    static final int AUTO_SCROLL_EDGE = 14;
    static final double AUTO_SCROLL_PIXELS_PER_SECOND = 140.0;
    private static final double TICKS_PER_SECOND = 20.0;

    private final UiFlow rowFlow;
    private final UiScrollView scroller;
    private final List<UiNode> childrenView;
    private final RetainedRows<K, R> retained = new RetainedRows<>();

    private final List<K> keys = new ArrayList<>();
    private final List<R> rows = new ArrayList<>();

    private int rowGap;
    private int viewportHeight;
    private boolean interactive;
    private boolean reorderEnabled;
    private @Nullable BiConsumer<K, Integer> onReorder;
    private @Nullable BiConsumer<K, MouseButtonEvent> onItemClick;

    private @Nullable DragState<K> drag;

    public UiKeyedList(int viewportHeight, int rowGap, boolean interactive) {
        this.rowGap = Math.max(0, rowGap);
        this.viewportHeight = Math.max(1, viewportHeight);
        this.interactive = interactive;

        this.rowFlow = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(this.rowGap);
        this.scroller = new UiScrollView(UiSizing.fill(100), UiSizing.fill(100), this.rowFlow)
            .interactive(interactive)
            .scrollbarThickness(UiTokens.density().scrollbarThickness())
            .scrollbarColor(UiTokens.colors().scrollbar());
        this.childrenView = Collections.singletonList(this.scroller);
        this.attachChild(this.scroller);
        this.sizing(UiSizing.fill(100), UiSizing.fixed(this.viewportHeight));
    }

    public UiKeyedList<K, T, R> reorderable(boolean enabled, @Nullable BiConsumer<K, Integer> onReorder) {
        this.reorderEnabled = enabled && onReorder != null;
        this.onReorder = onReorder;
        if (!this.reorderEnabled) {
            this.drag = null;
        }
        return this;
    }

    public UiKeyedList<K, T, R> onItemClick(@Nullable BiConsumer<K, MouseButtonEvent> onItemClick) {
        this.onItemClick = onItemClick;
        return this;
    }

    public UiKeyedList<K, T, R> scrollbarThickness(int thickness) {
        this.scroller.scrollbarThickness(thickness);
        return this;
    }

    public UiKeyedList<K, T, R> scrollbarColor(int argb) {
        this.scroller.scrollbarColor(argb);
        return this;
    }

    public void flashScrollbar() {
        this.scroller.flashScrollbar();
    }

    public void scrollToOffset(double offset, boolean instant) {
        this.scroller.scrollToOffset(offset, instant);
    }

    public void reconcile(
        List<T> items,
        Function<T, K> keyExtractor,
        BiFunction<T, Integer, R> creator,
        RetainedRows.RowUpdater<R, T> updater,
        int viewportHeight,
        boolean interactive
    ) {
        int safeHeight = Math.max(1, viewportHeight);
        if (this.viewportHeight != safeHeight) {
            this.viewportHeight = safeHeight;
            this.verticalSizing(UiSizing.fixed(safeHeight));
        }
        if (this.interactive != interactive) {
            this.interactive = interactive;
            this.scroller.interactive(interactive);
            if (!interactive) {
                this.drag = null;
            }
        }

        var nextRows = this.retained.reconcile(items, keyExtractor, creator, updater);
        this.keys.clear();
        for (var item : items) {
            this.keys.add(keyExtractor.apply(item));
        }
        this.rows.clear();
        this.rows.addAll(nextRows);
        this.rowFlow.setChildren(this.rows);

        if (this.drag != null && !this.keys.contains(this.drag.key)) {
            this.drag = null;
        }
    }

    public List<R> rows() {
        return Collections.unmodifiableList(this.rows);
    }

    public boolean isDragging() {
        return this.drag != null && this.drag.dragging;
    }

    public @Nullable K draggedKey() {
        return this.drag != null && this.drag.dragging ? this.drag.key : null;
    }

    public boolean isPointerInsideViewport(double mouseX, double mouseY) {
        return this.scroller.isPointerInsideViewport(mouseX, mouseY);
    }

    public boolean scrollbarCaptured() {
        return this.scroller.thumbCaptured();
    }

    public double scrollOffset() {
        return this.scroller.scrollOffset();
    }

    public void restoreScrollOffset(double offset) {
        this.scroller.restoreScrollOffset(offset);
    }

    public void onScroll(BiConsumer<Double, Boolean> listener) {
        this.scroller.onScroll(listener);
    }

    @Override
    public List<UiNode> children() {
        return this.childrenView;
    }

    @Override
    protected void onLayout() {
        this.scroller.layout(this.x, this.y, this.width, this.height);
    }

    @Override
    public @Nullable UiNode childAt(double px, double py) {
        if (!this.isInBoundingBox(px, py)) {
            return null;
        }
        if (this.reorderEnabled && this.interactive && this.scroller.isPointerInsideViewport(px, py)) {
            var hit = this.scroller.childAt(px, py);
            return hit != null ? hit : this;
        }
        return super.childAt(px, py);
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (!this.reorderEnabled || !this.interactive
            || !InputCompat.isPrimaryClick(event)
            || !this.scroller.isPointerInsideViewport(event.x(), event.y())) {
            return false;
        }
        int rowIndex = this.rowIndexAt(event.y());
        if (rowIndex < 0) {
            return false;
        }
        this.drag = new DragState<>(this.keys.get(rowIndex), rowIndex, event.y(), System.nanoTime());
        return true;
    }

    @Override
    public boolean onMouseDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        if (this.drag == null || !InputCompat.isPrimaryClick(event)) {
            return false;
        }
        this.drag.pointerY = event.y();
        if (!this.drag.dragging) {
            boolean heldEnough = System.nanoTime() - this.drag.pressedNanos >= DRAG_HOLD_NANOS;
            boolean movedEnough = Math.abs(event.y() - this.drag.startY) >= 4.0;
            if (heldEnough || movedEnough) {
                this.drag.dragging = true;
            }
        }
        if (this.drag.dragging) {
            this.drag.targetIndex = this.insertionIndexAt(event.y());
            return true;
        }
        return false;
    }

    @Override
    public boolean onMouseUp(MouseButtonEvent event) {
        if (this.drag == null) {
            return false;
        }
        var finished = this.drag;
        this.drag = null;
        if (finished.dragging && this.onReorder != null) {
            int sourceIndex = this.keys.indexOf(finished.key);
            int target = computeDropIndex(sourceIndex, finished.targetIndex, this.keys.size());
            if (sourceIndex >= 0 && target != sourceIndex) {
                this.onReorder.accept(finished.key, target);
            }
            return true;
        }
        if (!finished.dragging && this.onItemClick != null
            && this.scroller.isPointerInsideViewport(event.x(), event.y())) {
            this.onItemClick.accept(finished.key, event);
            return true;
        }
        return false;
    }

    @Override
    public void update(float delta, int mouseX, int mouseY) {
        super.update(delta, mouseX, mouseY);
        if (this.drag != null) {
            if (!this.drag.dragging && System.nanoTime() - this.drag.pressedNanos >= DRAG_HOLD_NANOS) {
                this.drag.dragging = true;
            }
            if (this.drag.dragging) {
                double autoScroll = autoScrollDistance(this.drag.pointerY, this.y, this.height, delta);
                if (autoScroll != 0.0) {
                    this.scroller.scrollByPixels(autoScroll);
                }
                this.drag.targetIndex = this.insertionIndexAt(this.drag.pointerY);
            }
        }
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.scroller.draw(graphics, mouseX, mouseY, partialTick, delta);

        if (this.drag != null && this.drag.dragging && !this.rows.isEmpty()) {
            int indicatorY = this.indicatorScreenY(this.drag.targetIndex);
            int clampedY = Math.clamp(indicatorY, this.y, this.y + this.height - 2);
            graphics.fill(this.x + 2, clampedY, this.x + this.width - 2, clampedY + 2, UiTokens.colors().accent());
        }
    }

    private int rowIndexAt(double viewportY) {
        double contentY = this.scroller.toChildY(viewportY);
        for (int i = 0; i < this.rows.size(); i++) {
            var row = this.rows.get(i);
            if (contentY >= row.y() && contentY < row.y() + row.height()) {
                return i;
            }
        }
        return -1;
    }

    private int insertionIndexAt(double viewportY) {
        double contentY = this.scroller.toChildY(viewportY);
        for (int i = 0; i < this.rows.size(); i++) {
            var row = this.rows.get(i);
            double mid = row.y() + row.height() / 2.0;
            if (contentY < mid) {
                return i;
            }
        }
        return this.rows.size();
    }

    private int indicatorScreenY(int insertionIndex) {
        double scroll = this.scroller.currentScrollPosition();
        if (insertionIndex <= 0) {
            return (int) Math.round(this.rows.getFirst().y() - scroll);
        }
        if (insertionIndex >= this.rows.size()) {
            var last = this.rows.getLast();
            return (int) Math.round(last.y() + last.height() - scroll - 1);
        }
        var next = this.rows.get(insertionIndex);
        return (int) Math.round(next.y() - this.rowGap / 2.0 - scroll);
    }

    public static int computeDropIndex(int sourceIndex, int insertionIndex, int size) {
        if (sourceIndex < 0 || size <= 1) {
            return sourceIndex;
        }
        int clamped = Math.clamp(insertionIndex, 0, size);
        int adjusted = clamped > sourceIndex ? clamped - 1 : clamped;
        return Math.clamp(adjusted, 0, size - 1);
    }

    public static double autoScrollDistance(double pointerY, int top, int height, float deltaTicks) {
        if (height <= 0 || deltaTicks <= 0f) {
            return 0.0;
        }
        double seconds = deltaTicks / TICKS_PER_SECOND;
        int bottom = top + height;
        if (pointerY < top + AUTO_SCROLL_EDGE) {
            double intensity = Math.clamp((top + AUTO_SCROLL_EDGE - pointerY) / AUTO_SCROLL_EDGE, 0.0, 1.0);
            return -AUTO_SCROLL_PIXELS_PER_SECOND * intensity * seconds;
        }
        if (pointerY > bottom - AUTO_SCROLL_EDGE) {
            double intensity = Math.clamp((pointerY - (bottom - AUTO_SCROLL_EDGE)) / AUTO_SCROLL_EDGE, 0.0, 1.0);
            return AUTO_SCROLL_PIXELS_PER_SECOND * intensity * seconds;
        }
        return 0.0;
    }

    private static final class DragState<K> {
        private final K key;
        private final double startY;
        private final long pressedNanos;
        private double pointerY;
        private int targetIndex;
        private boolean dragging;

        private DragState(K key, int initialIndex, double startY, long pressedNanos) {
            this.key = Objects.requireNonNull(key, "key");
            this.targetIndex = initialIndex;
            this.startY = startY;
            this.pointerY = startY;
            this.pressedNanos = pressedNanos;
        }
    }
}
