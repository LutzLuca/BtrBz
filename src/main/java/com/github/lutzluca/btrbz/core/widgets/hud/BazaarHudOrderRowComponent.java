package com.github.lutzluca.btrbz.core.widgets.hud;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarOrderText;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Two-line HUD row with categorical state above order identity and market position. */
final class BazaarHudOrderRowComponent extends UiNode {
    static final int ICON_SIZE = 16;
    static final int LEFT_PADDING = WidgetLayoutTokens.ROW_HORIZONTAL_PADDING + 1;
    static final int RIGHT_PADDING = WidgetLayoutTokens.ROW_HORIZONTAL_PADDING - 1;
    static final int HEIGHT = 21;

    private final TextCompat.RetainedRow retainedText = new TextCompat.RetainedRow();

    private BazaarWidgetViewData.Order order;
    private Component productName;
    private Component identity;
    private List<Component> marketCandidates;

    private @Nullable UiItem item;
    private List<UiNode> itemView = List.of();
    private @Nullable LayoutKey lastLayoutKey;
    private @Nullable BazaarOrderText.RowLayout drawLayout;
    private int drawLayoutWidth = -1;
    private long drawLayoutRevision = -1;

    BazaarHudOrderRowComponent(BazaarWidgetViewData.Order order, BazaarOrdersWidgetConfig options) {
        this.sizing(UiSizing.fill(100), UiSizing.fixed(HEIGHT));
        this.update(order, options);
    }

    void update(BazaarWidgetViewData.Order order, BazaarOrdersWidgetConfig options) {
        var productName = UiStyles.productName(order.nativeName(), options.abbreviateEnchanted);
        var itemStack = order.itemStack();
        var identity = BazaarOrderText.orderIdentity(order);
        var marketCandidates = BazaarOrderText.marketPositionCandidates(
            order, options.showQueue, options.showUndercutGap);

        var layoutKey = new LayoutKey(
            productName, itemStack.isPresent(), order.side(), order.status(),
            identity, marketCandidates);

        boolean layoutChanged = !layoutKey.equals(this.lastLayoutKey);

        this.order = order;
        this.productName = productName;
        this.identity = identity;
        this.marketCandidates = marketCandidates;

        var previousItem = this.item;
        this.item = BazaarUi.reconcileItem(this.item, itemStack, ICON_SIZE);
        if (this.item != previousItem) {
            this.itemView = this.item == null ? List.of() : List.of(this.item);
            if (this.item != null) {
                this.attachChild(this.item);
            }
            this.invalidateLayout();
        }

        if (layoutChanged) {
            this.lastLayoutKey = layoutKey;
            this.drawLayout = null;
        }
    }

    @Override
    protected void onLayout() {
        if (this.item == null) {
            return;
        }

        int iconX = this.x + LEFT_PADDING;
        int iconY = this.y + (HEIGHT - ICON_SIZE) / 2;
        this.itemComponent().layout(iconX, iconY, ICON_SIZE, ICON_SIZE);
    }

    @Override
    public List<UiNode> children() {
        return this.itemView;
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        if (this.order.status() == BazaarWidgetViewData.OrderStatus.Undercut) {
            graphics.fill(this.x, this.y + 1, this.x + 2, this.y + this.height - 1,
                UiTokens.colors().warning());
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);

        if (this.item != null) {
            this.itemComponent().draw(graphics, mouseX, mouseY, partialTick, delta);
        }

        var font = Minecraft.getInstance().font;
        long revision = TextRenderRevision.current();

        if (this.drawLayout == null || this.drawLayoutWidth != this.width || this.drawLayoutRevision != revision) {
            int textLeft = LEFT_PADDING + (this.item == null ? 0 : ICON_SIZE + WidgetLayoutTokens.ORDER_TEXT_GAP);
            int right = this.width - RIGHT_PADDING;
            this.drawLayout = BazaarOrderText.computeRowLayout(
                font,
                textLeft,
                right,
                this.productName,
                this.order.side(),
                this.order.status(),
                this.identity,
                this.marketCandidates);
            this.drawLayoutWidth = this.width;
            this.drawLayoutRevision = revision;
        }

        this.drawLayout.draw(
            this.retainedText, graphics, font, this.x, this.y + 1, this.y + 11,
            this.order.side(), this.order.status());
    }

    private UiItem itemComponent() {
        return Objects.requireNonNull(this.item, "item");
    }

    private record LayoutKey(
        Component productName,
        boolean hasItem,
        BazaarWidgetViewData.OrderSide side,
        BazaarWidgetViewData.OrderStatus status,
        Component identity,
        List<Component> marketCandidates
    ) {
        private LayoutKey {
            productName = productName.copy();
            marketCandidates = List.copyOf(marketCandidates);
        }
    }
}
