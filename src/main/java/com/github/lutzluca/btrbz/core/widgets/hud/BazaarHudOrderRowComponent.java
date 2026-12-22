package com.github.lutzluca.btrbz.core.widgets.hud;

import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiText;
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
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Two-line HUD row with categorical state above order identity and market position. */
final class BazaarHudOrderRowComponent extends UiNode {
    static final int ICON_SIZE = 16;
    static final int LEFT_PADDING = WidgetLayoutTokens.ROW_HORIZONTAL_PADDING - 1;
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
    private @Nullable DrawLayout drawLayout;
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
        super.draw(graphics, mouseX, mouseY, partialTick, delta);

        if (this.item != null) {
            this.itemComponent().draw(graphics, mouseX, mouseY, partialTick, delta);
        }

        long revision = TextRenderRevision.current();

        if (this.drawLayout == null || this.drawLayoutWidth != this.width || this.drawLayoutRevision != revision) {
            this.drawLayout = this.computeDrawLayout();
            this.drawLayoutWidth = this.width;
            this.drawLayoutRevision = revision;
        }

        var layout = this.drawLayout;
        var font = Minecraft.getInstance().font;
        int firstY = this.y + 1;
        int secondY = this.y + 11;

        this.retainedText.begin();

        this.retainedText.draw(graphics, font, layout.productName(),
            this.x + layout.productX(), firstY, UiTokens.colors().textPrimary(), false);
        this.retainedText.draw(graphics, font, layout.status(),
            this.x + layout.statusX(), firstY, UiStyles.argb(this.order.status().role()), false);
        this.retainedText.draw(graphics, font, layout.side(),
            this.x + layout.sideX(), firstY, UiStyles.argb(this.order.side().role()), false);

        if (layout.identity() != null) {
            this.retainedText.draw(graphics, font, layout.identity(),
                this.x + layout.identityX(), secondY, UiTokens.colors().textSecondary(), false);
        }

        if (layout.market() != null) {
            this.retainedText.draw(graphics, font, layout.market(),
                this.x + layout.marketX(), secondY, UiTokens.colors().textSecondary(), false);
        }
    }

    private DrawLayout computeDrawLayout() {
        var font = Minecraft.getInstance().font;
        int x = LEFT_PADDING;
        if (this.item != null) {
            x += ICON_SIZE + WidgetLayoutTokens.ORDER_TEXT_GAP;
        }

        var side = Component.literal(this.order.side().label());
        var status = Component.literal(this.order.status().label()).withStyle(ChatFormatting.BOLD);
        int right = this.width - RIGHT_PADDING;
        int sideX = right - font.width(side);
        int statusX = sideX - WidgetLayoutTokens.ORDER_TEXT_GAP - font.width(status);

        Component identity = this.identity;
        var marketText = UiText.firstFittingText(
            this.marketCandidates,
            Math.max(0, right - x - font.width(identity) - WidgetLayoutTokens.ORDER_TEXT_GAP));
        int marketX = marketText.getString().isBlank() ? right : right - font.width(marketText);

        return new DrawLayout(
            UiText.ellipsize(this.productName, Math.max(
                0, statusX - WidgetLayoutTokens.ORDER_TEXT_GAP - x)),
            x,
            status.getVisualOrderText(), statusX,
            side.getVisualOrderText(), sideX,
            identity.getString().isBlank()
                ? null : UiText.ellipsize(identity, Math.max(
                    0, marketX - WidgetLayoutTokens.ORDER_TEXT_GAP - x)),
            x,
            marketText.getString().isBlank() ? null : marketText.getVisualOrderText(), marketX);
    }

    private UiItem itemComponent() {
        return Objects.requireNonNull(this.item, "item");
    }

    private record DrawLayout(
        FormattedCharSequence productName, int productX,
        FormattedCharSequence status, int statusX,
        FormattedCharSequence side, int sideX,
        @Nullable FormattedCharSequence identity, int identityX,
        @Nullable FormattedCharSequence market, int marketX
    ) {}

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
