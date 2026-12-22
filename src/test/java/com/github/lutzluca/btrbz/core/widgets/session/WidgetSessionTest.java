package com.github.lutzluca.btrbz.core.widgets.session;

import java.util.Optional;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Widget session")
class WidgetSessionTest {
    @Test
    void pendingContainerOnlyEnablesSharedPresentation() {
        var pending = new WidgetSession(1, false, false, true, Optional.empty(), Optional.of(BazaarMenuType.Main),
            Optional.empty(), Optional.empty(), 0);
        assertTrue(pending.showBazaarWidgets());
        assertTrue(pending.detachedCopy().showBazaarWidgets());
        assertFalse(pending.inBazaarContainer());
        assertFalse(pending.inBazaarMenu(BazaarMenuType.Item));
        assertFalse(pending.inBazaarMenu(BazaarMenuType.ItemGroup));
        var rejected = new WidgetSession(1, false, false, Optional.empty(), Optional.of(BazaarMenuType.Main),
            Optional.empty(), Optional.empty(), 0);
        assertFalse(rejected.showBazaarWidgets());
        assertFalse(pending.samePresentationContext(rejected));
    }

    @Test
    @DisplayName("does not expose stale menus as container contexts")
    void excludesStaleMenuFromCustomScreen() {
        var session = new WidgetSession(
            8, false, true, Optional.of(BazaarMenuType.Orders), Optional.empty(),
            Optional.empty(), Optional.empty(), 0);
        assertFalse(session.inBazaarMenu(BazaarMenuType.Orders));
    }
}
