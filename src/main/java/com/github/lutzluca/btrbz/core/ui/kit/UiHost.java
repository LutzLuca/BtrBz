package com.github.lutzluca.btrbz.core.ui.kit;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Single owner of layout, focus, Tab traversal, button-scoped mouse capture, overlays, and tooltips.
 */
public final class UiHost<R extends UiNode> {
    private final R root;
    private final List<OverlayEntry> overlays = new ArrayList<>();

    private int x;
    private int y;
    private int width;
    private int height;
    private boolean layoutDirty = true;
    private long layoutPassId;

    private @Nullable UiNode focused;
    private boolean keyboardFocusVisible;
    private @Nullable UiNode mouseCapture;
    private int capturedButton = -1;
    private long lastFrameNanos;
    private @Nullable TooltipDelayState<UiNode> tooltipDelay;

    public UiHost(R root, int x, int y, int width, int height) {
        this.root = Objects.requireNonNull(root, "root");
        this.x = x;
        this.y = y;
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        this.root.attach(null, this);
    }

    public R root() {
        return this.root;
    }

    public UiHost<R> tooltipDelayMillis(long delayMillis) {
        this.tooltipDelay = delayMillis > 0 ? new TooltipDelayState<>(delayMillis) : null;
        return this;
    }

    public @Nullable UiNode focused() {
        return this.focused;
    }

    /** True only while focus was last moved by keyboard navigation, like CSS {@code :focus-visible}. */
    public boolean isKeyboardFocusVisible() {
        return this.keyboardFocusVisible;
    }

    public boolean isCapturingMouse() {
        return this.mouseCapture != null;
    }

    public boolean hasOverlays() {
        return !this.overlays.isEmpty();
    }

    public void pushOverlay(UiNode content, boolean dimBackdrop, boolean dismissOnOutsideClick) {
        this.pushOverlay(content, dimBackdrop, dismissOnOutsideClick, () -> {});
    }

    public void pushOverlay(
        UiNode content,
        boolean dimBackdrop,
        boolean dismissOnOutsideClick,
        Runnable onDismiss
    ) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(onDismiss, "onDismiss");
        var previousFocus = this.focused;
        this.clearMouseCapture();
        this.focus(null);
        content.attach(null, this);
        this.overlays.add(new OverlayEntry(content, dimBackdrop, dismissOnOutsideClick, onDismiss, previousFocus));
        this.layoutDirty = true;
    }

    public boolean popOverlay() {
        if (this.overlays.isEmpty()) {
            return false;
        }
        var removed = this.overlays.removeLast();
        this.clearMouseCapture();
        removed.content().detach();
        removed.onDismiss().run();
        if (removed.previousFocus() != null && removed.previousFocus().isAttached()
            && removed.previousFocus().visible()) {
            this.focus(removed.previousFocus());
        } else {
            this.focus(null);
        }
        this.layoutDirty = true;
        return true;
    }

    public void clearOverlays() {
        while (!this.overlays.isEmpty()) {
            this.popOverlay();
        }
    }

    public void focus(@Nullable UiNode target) {
        if (target != null && (!target.isAttached() || !target.visible() || !target.canFocus())) {
            target = null;
        }
        if (this.focused == target) {
            return;
        }
        var previous = this.focused;
        this.focused = target;
        if (previous != null) {
            previous.onFocusLost();
        }
        if (target != null) {
            target.onFocusGained();
        }
    }

    public void focus(@Nullable UiNode target, boolean keyboardFocusVisible) {
        this.focus(target);
        this.keyboardFocusVisible = keyboardFocusVisible && this.focused != null;
    }

    public void markLayoutDirty() {
        this.layoutDirty = true;
        this.layoutPassId++;
    }

    long layoutPassId() {
        return this.layoutPassId;
    }

    public void moveAndResize(int x, int y, int width, int height) {
        int safeW = Math.max(1, width);
        int safeH = Math.max(1, height);
        if (this.x != x || this.y != y || this.width != safeW || this.height != safeH) {
            this.x = x;
            this.y = y;
            this.width = safeW;
            this.height = safeH;
            this.layoutDirty = true;
        }
        this.ensureLayout();
    }

    public void ensureLayout() {
        if (!this.layoutDirty) {
            return;
        }
        this.layoutDirty = false;
        this.layoutPassId++;
        this.root.layout(this.x, this.y, this.width, this.height);
        for (var overlay : this.overlays) {
            overlay.content().layout(this.x, this.y, this.width, this.height);
        }
    }

    public void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        this.ensureLayout();
        float delta = this.computeDeltaTicks();
        this.root.update(delta, mouseX, mouseY);
        for (var overlay : this.overlays) {
            overlay.content().update(delta, mouseX, mouseY);
        }
        this.ensureLayout();

        int rootMouseX = this.overlays.isEmpty() ? mouseX : this.x - 10_000;
        int rootMouseY = this.overlays.isEmpty() ? mouseY : this.y - 10_000;
        this.root.draw(graphics, rootMouseX, rootMouseY, partialTick, delta);

        for (int index = 0; index < this.overlays.size(); index++) {
            var overlay = this.overlays.get(index);
            if (overlay.dimBackdrop()) {
                graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().scrim());
            }
            boolean topmost = index == this.overlays.size() - 1;
            int ovMouseX = topmost ? mouseX : this.x - 10_000;
            int ovMouseY = topmost ? mouseY : this.y - 10_000;
            overlay.content().draw(graphics, ovMouseX, ovMouseY, partialTick, delta);
        }
    }

    public void renderTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        this.ensureLayout();
        if (this.mouseCapture != null) {
            if (this.tooltipDelay != null) {
                this.tooltipDelay.reset();
            }
            return;
        }
        var layer = this.activeLayer();
        var target = layer.childAt(mouseX, mouseY);
        while (target != null) {
            double localX = target.rootToLocalX(mouseX);
            double localY = target.rootToLocalY(mouseY);
            if (target.shouldDrawTooltip(localX, localY)) {
                if (this.tooltipDelay != null && !this.tooltipDelay.ready(target, System.nanoTime())) {
                    return;
                }
                target.drawTooltip(graphics, mouseX, mouseY);
                return;
            }
            target = target.parent();
        }
        if (this.tooltipDelay != null) {
            this.tooltipDelay.ready(null, System.nanoTime());
        }
    }

    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        this.keyboardFocusVisible = false;
        if (this.mouseCapture != null && event.button() != this.capturedButton) {
            return true;
        }
        this.ensureLayout();
        if (!this.overlays.isEmpty()) {
            var top = this.overlays.getLast();
            var hit = top.content().childAt(event.x(), event.y());
            if (hit == null || hit == top.content()) {
                if (top.dismissOnOutsideClick()) {
                    this.popOverlay();
                }
                return true;
            }
            this.dispatchMouseDown(hit, event, doubled);
            return true;
        }

        var hit = this.root.childAt(event.x(), event.y());
        return this.dispatchMouseDown(hit, event, doubled);
    }

    private boolean dispatchMouseDown(@Nullable UiNode hit, MouseButtonEvent event, boolean doubled) {
        var candidate = hit;
        while (candidate != null) {
            var localEvent = InputCompat.at(
                event,
                candidate.rootToLocalX(event.x()),
                candidate.rootToLocalY(event.y()));
            this.mouseCapture = candidate;
            this.capturedButton = event.button();
            if (candidate.onMouseDown(localEvent, doubled)) {
                if (!candidate.isAttached() || !candidate.visible()) {
                    this.clearMouseCapture();
                } else {
                    this.focus(candidate.canFocus() ? candidate : null);
                }
                return true;
            }
            this.clearMouseCapture();
            candidate = candidate.parent();
        }

        this.focus(hit != null && hit.canFocus() ? hit : null);
        return false;
    }

    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (this.mouseCapture == null || event.button() != this.capturedButton) {
            return false;
        }
        if (!this.mouseCapture.isAttached() || !this.mouseCapture.visible()) {
            this.clearMouseCapture();
            return false;
        }
        double scale = this.mouseCapture.inheritedScale();
        var localEvent = InputCompat.at(
            event,
            this.mouseCapture.rootToLocalX(event.x()),
            this.mouseCapture.rootToLocalY(event.y()));
        return this.mouseCapture.onMouseDrag(localEvent, deltaX / scale, deltaY / scale);
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.mouseCapture == null || event.button() != this.capturedButton) {
            return false;
        }
        var target = this.mouseCapture;
        this.clearMouseCapture();
        if (!target.isAttached()) {
            return false;
        }
        var localEvent = InputCompat.at(
            event,
            target.rootToLocalX(event.x()),
            target.rootToLocalY(event.y()));
        return target.onMouseUp(localEvent);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        this.ensureLayout();
        var layer = this.activeLayer();
        var candidate = layer.childAt(mouseX, mouseY);
        while (candidate != null) {
            double localX = candidate.rootToLocalX(mouseX);
            double localY = candidate.rootToLocalY(mouseY);
            if (candidate.onMouseScroll(localX, localY, verticalAmount)) {
                if (this.tooltipDelay != null) {
                    this.tooltipDelay.reset();
                }
                return true;
            }
            candidate = candidate.parent();
        }
        return !this.overlays.isEmpty();
    }

    public boolean keyPressed(KeyEvent event) {
        if (InputCompat.isEscapeKey(event) && !this.overlays.isEmpty()) {
            this.popOverlay();
            return true;
        }
        if (InputCompat.isTabKey(event)) {
            return cycleFocus(event.hasShiftDown(), this) || !this.overlays.isEmpty();
        }
        if (this.focused != null && this.focused.isAttached() && this.focused.visible()) {
            if (this.focused.onKeyPress(event)) {
                return true;
            }
        }
        return !this.overlays.isEmpty();
    }

    public boolean charTyped(CharacterEvent event) {
        if (this.focused != null && this.focused.isAttached() && this.focused.visible()) {
            if (this.focused.onCharTyped(event)) {
                return true;
            }
        }
        return !this.overlays.isEmpty();
    }

    /** Traverse the visible hosts of a single screen in order, wrapping only at the screen boundary. */
    public static boolean cycleFocus(boolean reverse, UiHost<?>... hosts) {
        var focusables = new ArrayList<UiNode>();
        UiNode current = null;
        for (var host : hosts) {
            if (host == null) {
                continue;
            }
            if (host.focused != null) {
                current = host.focused;
            }
            collectFocusables(host.activeLayer(), focusables);
        }
        if (focusables.isEmpty()) {
            if (current != null) {
                current.host().focus(null);
            }
            return false;
        }
        int currentIndex = focusables.indexOf(current);
        int nextIndex;
        if (currentIndex < 0) {
            nextIndex = reverse ? focusables.size() - 1 : 0;
        } else {
            nextIndex = Math.floorMod(currentIndex + (reverse ? -1 : 1), focusables.size());
        }
        var target = focusables.get(nextIndex);
        var owner = target.host();
        if (current != null && current.host() != owner) {
            current.host().focus(null);
        }
        owner.focus(target);
        owner.keyboardFocusVisible = true;
        owner.ensureLayout();
        for (var parent = target.parent(); parent != null; parent = parent.parent()) {
            if (parent instanceof UiScrollView scroll) {
                scroll.reveal(target);
                break;
            }
        }
        return true;
    }

    public void dispose() {
        this.clearMouseCapture();
        this.focus(null);
        for (var overlay : this.overlays) {
            overlay.content().detach();
        }
        this.overlays.clear();
        this.root.detach();
    }

    void onNodeDetached(UiNode node) {
        if (this.focused == node) {
            this.focused = null;
        }
        if (this.mouseCapture == node) {
            this.clearMouseCapture();
        }
    }

    void onNodeHidden(UiNode node) {
        if (this.focused != null && isDescendantOrSelf(node, this.focused)) {
            this.focus(null);
        }
        if (this.mouseCapture != null && isDescendantOrSelf(node, this.mouseCapture)) {
            this.clearMouseCapture();
        }
    }

    private void clearMouseCapture() {
        this.mouseCapture = null;
        this.capturedButton = -1;
    }

    private UiNode activeLayer() {
        return this.overlays.isEmpty() ? this.root : this.overlays.getLast().content();
    }

    private static void collectFocusables(UiNode node, List<UiNode> out) {
        if (!node.visible()) {
            return;
        }
        if (node.canFocus()) {
            out.add(node);
        }
        for (var child : node.children()) {
            collectFocusables(child, out);
        }
    }

    private static boolean isDescendantOrSelf(UiNode ancestor, UiNode candidate) {
        var current = candidate;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            current = current.parent();
        }
        return false;
    }

    private float computeDeltaTicks() {
        long now = System.nanoTime();
        if (this.lastFrameNanos == 0L) {
            this.lastFrameNanos = now;
            return 0f;
        }
        float delta = (float) ((now - this.lastFrameNanos) / 50_000_000.0);
        this.lastFrameNanos = now;
        return Math.clamp(delta, 0f, 5f);
    }

    private record OverlayEntry(
        UiNode content,
        boolean dimBackdrop,
        boolean dismissOnOutsideClick,
        Runnable onDismiss,
        @Nullable UiNode previousFocus
    ) {}
}
