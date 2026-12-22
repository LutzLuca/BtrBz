package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** A retained keyed list for ordinary Bazaar rows backed by {@link UiKeyedList}. */
public final class BazaarOrderListComponent extends UiNode {
    private final UiKeyedList<String, BazaarOrderRowComponent.BazaarRow, BazaarOrderRowComponent> list;
    private final List<UiNode> children;

    public BazaarOrderListComponent(boolean hoverable, int rowHeight, int height) {
        this.list = new UiKeyedList<>(height, WidgetLayoutTokens.LIST_GAP, hoverable);
        this.children = Collections.singletonList(this.list);
        this.attachChild(this.list);
        this.sizing(UiSizing.fill(100), UiSizing.fixed(Math.max(1, height)));
    }

    public void update(
        List<BazaarOrderRowComponent.BazaarRow> rowData,
        boolean hoverable,
        int rowHeight,
        int height
    ) {
        boolean reserveScrollbarSpace = WidgetLayoutTokens.requiresScrollbar(rowHeight, rowData.size(), height);
        int normalizedHeight = Math.max(1, height);
        this.verticalSizing(UiSizing.fixed(normalizedHeight));

        this.list.reconcile(
            rowData,
            BazaarOrderRowComponent.BazaarRow::id,
            (data, _) -> new BazaarOrderRowComponent(data, hoverable, rowHeight, reserveScrollbarSpace),
            (row, data, _) -> row.update(data, hoverable, rowHeight, reserveScrollbarSpace),
            normalizedHeight,
            hoverable);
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

        boolean suppressRowHover = !this.list.isPointerInsideViewport(mouseX, mouseY)
            || this.list.scrollbarCaptured();
        for (var row : this.list.rows()) {
            row.suppressHover(suppressRowHover);
        }

        this.list.draw(graphics, mouseX, mouseY, partialTick, delta);
    }
}
