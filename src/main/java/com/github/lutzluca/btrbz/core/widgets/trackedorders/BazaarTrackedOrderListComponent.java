package com.github.lutzluca.btrbz.core.widgets.trackedorders;

import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiMath;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.data.OrderModels.TrackedOrderId;
import java.util.Collections;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Retained tracked-order rows over {@link UiKeyedList} reorder mechanics. */
final class BazaarTrackedOrderListComponent extends UiNode {
    private final UiKeyedList<TrackedOrderId, BazaarWidgetViewData.Order, BazaarTrackedOrderRowComponent> list;
    private final List<UiNode> children;

    BazaarTrackedOrderListComponent() {
        this.list = new UiKeyedList<>(
            BazaarTrackedOrderRowComponent.STANDARD_HEIGHT, WidgetLayoutTokens.LIST_GAP, true);
        this.children = Collections.singletonList(this.list);
        this.attachChild(this.list);
        this.sizing(UiSizing.fill(100), UiSizing.fixed(BazaarTrackedOrderRowComponent.STANDARD_HEIGHT));
    }

    void update(
        List<BazaarWidgetViewData.Order> orders,
        TrackedOrdersWidgetConfig options,
        boolean interactive,
        Function<BazaarWidgetViewData.Order, List<Component>> tooltipProvider,
        Consumer<TrackedOrdersAction> actions
    ) {
        int viewportHeight = viewportHeight(options, orders.size());
        boolean reserveScrollbarSpace = WidgetLayoutTokens.requiresScrollbar(
            rowHeight(options), orders.size(), viewportHeight);
        boolean manual = interactive && options.sort == TrackedOrdersWidgetConfig.TrackedSort.Manual;

        this.verticalSizing(UiSizing.fixed(viewportHeight));
        this.list.reorderable(manual, manual
            ? (key, index) -> actions.accept(new TrackedOrdersAction.Reorder(key, index))
            : null);

        this.list.reconcile(
            orders,
            BazaarWidgetViewData.Order::id,
            (order, _) -> new BazaarTrackedOrderRowComponent(
                this.list, order, options, tooltipProvider.apply(order), interactive, reserveScrollbarSpace),
            (row, order, _) -> row.update(
                order, options, tooltipProvider.apply(order), interactive, reserveScrollbarSpace),
            viewportHeight,
            interactive);
    }

    double scrollOffset() {
        return this.list.scrollOffset();
    }

    void scrollOffset(double offset) {
        this.list.restoreScrollOffset(offset);
    }

    private static int viewportHeight(TrackedOrdersWidgetConfig options, int orderCount) {
        return WidgetLayoutTokens.configuredListViewportHeight(
            rowHeight(options), orderCount, options.visibleRows, true);
    }

    private static int rowHeight(TrackedOrdersWidgetConfig options) {
        return options.layout == TrackedOrdersWidgetConfig.TrackedLayout.Compact
            ? BazaarTrackedOrderRowComponent.COMPACT_HEIGHT
            : BazaarTrackedOrderRowComponent.STANDARD_HEIGHT;
    }

    public static OptionalInt visibleInsertionIndicatorY(int lineY, int viewportTop, int viewportBottom) {
        if (lineY < viewportTop - 1 || lineY > viewportBottom + 1) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(UiMath.clamp(lineY, viewportTop, viewportBottom));
    }

    @Override
    public List<UiNode> children() {
        return this.children;
    }

    @Override
    protected void onLayout() {
        this.list.layout(this.x, this.y, this.width, this.height);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        this.list.draw(graphics, mouseX, mouseY, partialTick, delta);
    }
}
