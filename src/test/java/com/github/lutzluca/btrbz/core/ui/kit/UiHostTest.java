package com.github.lutzluca.btrbz.core.ui.kit;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

final class UiHostTest {
    @Test
    void tabCyclesFocusAndOverlayTrapsAndRestoresFocus() {
        var first = focusableBox();
        var second = focusableBox();
        var root = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        root.child(first).child(second);

        var host = new UiHost<>(root, 0, 0, 100, 100);
        host.ensureLayout();

        var tab = new KeyEvent(InputConstants.KEY_TAB, 0, 0);
        Assertions.assertTrue(host.keyPressed(tab));
        Assertions.assertSame(first, host.focused());

        Assertions.assertTrue(host.keyPressed(tab));
        Assertions.assertSame(second, host.focused());

        var overlayButton = focusableBox();
        var overlay = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        overlay.child(overlayButton);

        var dismissed = new boolean[]{false};
        host.pushOverlay(overlay, true, true, () -> dismissed[0] = true);
        Assertions.assertNull(host.focused());

        Assertions.assertTrue(host.keyPressed(tab));
        Assertions.assertSame(overlayButton, host.focused());

        // Escape dismisses overlay and restores focus to previous node.
        var esc = new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0);
        Assertions.assertTrue(host.keyPressed(esc));
        Assertions.assertTrue(dismissed[0]);
        Assertions.assertFalse(host.hasOverlays());
        Assertions.assertSame(second, host.focused());
    }

    @Test
    void tabTraversesHostsInBothDirectionsAndRevealsScrolledControls() {
        var tabs = focusableBox();
        var bar = new UiHost<>(tabs, 0, 0, 100, 20);
        var first = focusableBox();
        var second = focusableBox();
        var body = UiFlow.vertical(UiSizing.fill(), UiSizing.content()).child(first).child(second);
        var scroll = new UiScrollView(UiSizing.fill(), UiSizing.fill(), body);
        var inspector = new UiHost<>(scroll, 0, 40, 100, 20);

        Assertions.assertTrue(UiHost.cycleFocus(false, null, bar, inspector));
        Assertions.assertTrue(tabs.isKeyboardFocused());
        UiHost.cycleFocus(false, bar, inspector);
        Assertions.assertNull(bar.focused());
        Assertions.assertTrue(first.isKeyboardFocused());
        UiHost.cycleFocus(false, bar, inspector);
        Assertions.assertTrue(second.isKeyboardFocused());
        Assertions.assertEquals(20, scroll.currentScrollPosition());
        UiHost.cycleFocus(false, bar, inspector);
        Assertions.assertTrue(tabs.isKeyboardFocused());
        Assertions.assertNull(inspector.focused());
        UiHost.cycleFocus(true, bar, inspector);
        Assertions.assertTrue(second.isKeyboardFocused());
        UiHost.cycleFocus(true, bar, inspector);
        Assertions.assertTrue(first.isKeyboardFocused());
        Assertions.assertEquals(0, scroll.currentScrollPosition());
    }

    @Test
    void detachingFocusedOrCapturedNodeClearsHostState() {
        var root = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        var host = new UiHost<>(root, 0, 0, 100, 100);

        var selfRemoving = new UiNode() {
            @Override
            public boolean canFocus() {
                return true;
            }

            @Override
            public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
                root.removeChild(this);
                return true;
            }
        };
        selfRemoving.sizing(UiSizing.fixed(50), UiSizing.fixed(20));
        root.child(selfRemoving);
        host.ensureLayout();

        var click = new MouseButtonEvent(10.0, 10.0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(host.mouseClicked(click, false));
        Assertions.assertFalse(host.isCapturingMouse());
        Assertions.assertNull(host.focused());
    }

    @Test
    void secondaryPressPreservesPrimaryCaptureUntilRelease() {
        var target = new UiNode() {
            private int releases;

            @Override
            public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
                return true;
            }

            @Override
            public boolean onMouseUp(MouseButtonEvent event) {
                Assertions.assertEquals(InputConstants.MOUSE_BUTTON_LEFT, event.button());
                this.releases++;
                return true;
            }
        };
        target.sizing(UiSizing.fixed(40), UiSizing.fixed(20));
        var root = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        root.child(target);
        var host = new UiHost<>(root, 0, 0, 100, 100);
        var primary = new MouseButtonEvent(10, 10, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        var secondary = new MouseButtonEvent(80, 80, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_RIGHT, 0));
        Assertions.assertTrue(host.mouseClicked(primary, false));
        host.mouseClicked(secondary, false);
        Assertions.assertFalse(host.mouseReleased(secondary));
        Assertions.assertTrue(host.isCapturingMouse());
        Assertions.assertTrue(host.mouseReleased(primary));
        Assertions.assertEquals(1, target.releases);
        Assertions.assertFalse(host.isCapturingMouse());
    }

    @Test
    void mouseFocusHidesFocusRingWhileTabNavigationShowsIt() {
        var button = clickableFocusableBox();
        var other = clickableFocusableBox();
        var root = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        root.child(button).child(other);
        var host = new UiHost<>(root, 0, 0, 100, 100);
        host.ensureLayout();

        var click = new MouseButtonEvent(10.0, 10.0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        Assertions.assertTrue(host.mouseClicked(click, false));
        host.mouseReleased(click);
        Assertions.assertTrue(button.isFocused());
        Assertions.assertFalse(button.isKeyboardFocused());

        var tab = new KeyEvent(InputConstants.KEY_TAB, 0, 0);
        Assertions.assertTrue(host.keyPressed(tab));
        Assertions.assertTrue(other.isFocused());
        Assertions.assertTrue(other.isKeyboardFocused());
        Assertions.assertFalse(button.isKeyboardFocused());

        Assertions.assertTrue(host.mouseClicked(click, false));
        host.mouseReleased(click);
        Assertions.assertTrue(button.isFocused());
        Assertions.assertFalse(button.isKeyboardFocused());
        Assertions.assertFalse(other.isKeyboardFocused());
    }

    @Test
    void nestedScrollViewHandsOffWheelEventsAtBoundaries() {
        var innerContent = UiFlow.vertical(UiSizing.fixed(80), UiSizing.fixed(60));
        var innerScroll = new UiScrollView(UiSizing.fixed(80), UiSizing.fixed(30), innerContent);
        var spacer = UiFlow.vertical(UiSizing.fixed(80), UiSizing.fixed(70));
        var outerContent = UiFlow.vertical(UiSizing.fixed(80), UiSizing.content())
            .child(innerScroll)
            .child(spacer);
        var outerScroll = new UiScrollView(UiSizing.fixed(80), UiSizing.fixed(40), outerContent);

        var host = new UiHost<>(outerScroll, 0, 0, 80, 40);
        host.ensureLayout();

        Assertions.assertEquals(30.0, innerScroll.maxScroll());
        Assertions.assertEquals(60.0, outerScroll.maxScroll());

        // First wheel-down events scroll the inner viewport until its bottom boundary.
        Assertions.assertTrue(host.mouseScrolled(10, 10, 0, -1.0));
        Assertions.assertEquals(15.0, innerScroll.scrollOffset());
        Assertions.assertEquals(0.0, outerScroll.scrollOffset());

        Assertions.assertTrue(host.mouseScrolled(10, 10, 0, -1.0));
        Assertions.assertEquals(30.0, innerScroll.scrollOffset());
        Assertions.assertEquals(0.0, outerScroll.scrollOffset());

        // At the inner bottom boundary, further wheel-down hands off to the outer scroll view.
        Assertions.assertTrue(host.mouseScrolled(10, 10, 0, -1.0));
        Assertions.assertEquals(30.0, innerScroll.scrollOffset());
        Assertions.assertEquals(15.0, outerScroll.scrollOffset());

        // Scrolling back up consumes in inner first, then hands off to outer at top boundary.
        innerScroll.scrollToOffset(0.0, true);
        Assertions.assertTrue(host.mouseScrolled(10, 10, 0, 1.0));
        Assertions.assertEquals(0.0, innerScroll.scrollOffset());
        Assertions.assertEquals(0.0, outerScroll.scrollOffset());
    }

    @Test
    void detachingAndReattachingNodeToAnotherHostInvalidatesMeasureCache() {
        var dynamicSize = new int[]{30};
        var node = new UiNode() {
            @Override
            protected int determineContentWidth(int availableWidth) {
                return dynamicSize[0];
            }

            @Override
            protected int determineContentHeight(int resolvedWidth, int availableHeight) {
                return 10;
            }
        };
        var rootA = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        rootA.child(node);
        var hostA = new UiHost<>(rootA, 0, 0, 100, 100);
        hostA.ensureLayout();
        Assertions.assertEquals(30, node.width());

        rootA.removeChild(node);
        dynamicSize[0] = 65;
        node.invalidateLayout();

        var rootB = UiFlow.vertical(UiSizing.fixed(100), UiSizing.fixed(100));
        rootB.child(node);
        var hostB = new UiHost<>(rootB, 0, 0, 100, 100);
        hostB.ensureLayout();
        Assertions.assertEquals(65, node.width());
    }

    private static UiNode clickableFocusableBox() {
        var node = new UiNode() {
            @Override
            public boolean canFocus() {
                return true;
            }

            @Override
            public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
                return true;
            }

            @Override
            public boolean onMouseUp(MouseButtonEvent event) {
                return true;
            }
        };
        node.sizing(UiSizing.fixed(40), UiSizing.fixed(20));
        return node;
    }

    private static UiNode focusableBox() {
        var node = new UiNode() {
            @Override
            public boolean canFocus() {
                return true;
            }
        };
        node.sizing(UiSizing.fixed(40), UiSizing.fixed(20));
        return node;
    }
}
