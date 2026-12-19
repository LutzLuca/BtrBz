package com.github.lutzluca.btrbz.core.widgets.ui;

import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Positioned canvas reconciling mounted {@link WidgetSlotComponent} children with proper host ownership. */
public final class WidgetCanvasComponent extends UiNode {
    private final List<WidgetSlotComponent> slots = new ArrayList<>();
    private final List<UiNode> slotView = Collections.unmodifiableList(this.slots);

    public WidgetCanvasComponent() {
        this.sizing(UiSizing.fill(100), UiSizing.fill(100));
    }

    public void synchronizeSlots(List<WidgetSlotComponent> nextSlots, boolean geometryChanged) {
        boolean orderChanged = !sameIdentityOrder(this.slots, nextSlots);
        if (!orderChanged) {
            if (geometryChanged) {
                this.invalidateLayout();
            }
            return;
        }

        for (var existing : this.slots) {
            if (!containsIdentity(nextSlots, existing)) {
                this.detachChild(existing);
            }
        }

        this.slots.clear();
        for (var slot : nextSlots) {
            this.slots.add(slot);
            if (slot.parent() != this || slot.host() != this.host) {
                this.attachChild(slot);
            }
        }

        this.invalidateLayout();
    }

    @Override
    public List<UiNode> children() {
        return this.slotView;
    }

    @Override
    protected void onLayout() {
        for (var slot : this.slots) {
            var bounds = slot.localBounds();
            slot.layout(this.x + bounds.x(), this.y + bounds.y(), bounds.width(), bounds.height());
        }
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
        if (!this.visible) {
            return;
        }
        super.draw(graphics, mouseX, mouseY, partialTick, delta);
        for (var slot : this.slots) {
            if (slot.visible()) {
                slot.draw(graphics, mouseX, mouseY, partialTick, delta);
            }
        }
    }

    private static boolean sameIdentityOrder(
        List<WidgetSlotComponent> current,
        List<WidgetSlotComponent> next
    ) {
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

    private static boolean containsIdentity(List<WidgetSlotComponent> list, WidgetSlotComponent target) {
        for (var slot : list) {
            if (slot == target) {
                return true;
            }
        }
        return false;
    }
}
