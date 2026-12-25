package com.github.lutzluca.btrbz.core.ui;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Shared item icon and styled product name row for search results and summaries. */
public final class ProductSearchRow extends UiFlow {
    private final @Nullable Runnable select;

    public ProductSearchRow(
        BazaarData data,
        IndexedProduct product,
        int width,
        boolean distinguishId,
        @Nullable Runnable select
    ) {
        this(
            data.productStack(product),
            product.formattedName(),
            distinguishId ? product.productId() : null,
            width,
            select);
    }

    public ProductSearchRow(
        Optional<ItemStack> icon,
        String formattedName,
        @Nullable String secondaryId,
        int width,
        @Nullable Runnable select
    ) {
        super(Axis.HORIZONTAL, UiSizing.fill(100), UiSizing.content());
        this.select = select;
        int padding = select == null ? 0 : 4;
        this.padding(UiInsets.of(padding));
        this.gap(5);
        this.verticalAlignment(UiAlign.Vertical.CENTER);
        this.cursor(select == null ? null : CursorTypes.POINTING_HAND);
        var name = UiStyles.productName(formattedName);

        icon.ifPresent(item -> this.child(new UiItem(item, 18)));
        var text = UiFlow.vertical(UiSizing.expand(100), UiSizing.content()).gap(2);
        int nameWidth = Math.max(45, width - (icon.isPresent() ? 23 : 0) - padding * 2);
        text.child(new UiLabel(name, UiTokens.colors().textPrimary()).maxWidth(nameWidth));
        if (secondaryId != null && !secondaryId.isBlank()) {
            text.child(new UiLabel(Component.literal(secondaryId), UiTokens.colors().textMuted())
                .maxWidth(nameWidth));
        }
        this.child(text);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        if (this.select != null && (this.isInBoundingBox(mouseX, mouseY) || this.isFocused())) {
            UiKitSurfaces.drawRoundedRect(
                graphics, this.x, this.y, this.width, this.height, UiTokens.colors().rowHover(), 3);
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
    }

    @Override
    public boolean canFocus() {
        return this.select != null;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
        if (this.select != null && InputCompat.isPrimaryClick(event)) {
            this.select.run();
            return true;
        }
        return false;
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        if (this.select != null && InputCompat.isConfirmKey(event)) {
            this.select.run();
            return true;
        }
        return false;
    }
}
