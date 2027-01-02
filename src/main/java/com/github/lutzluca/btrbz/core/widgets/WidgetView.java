package com.github.lutzluca.btrbz.core.widgets;

import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSize;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import java.util.function.Consumer;

public interface WidgetView<D, C, A> {
    UiNode root();

    void update(D data, C config, WidgetSession session, Consumer<A> actions);

    /** Arrange responsive content in the host's available logical space before measurement. */
    default void updateLayout(UiSize availableSpace) {}

    /** Update collapsed presentation and wire the host's collapse toggle callback for collapsible widgets. */
    default void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {}

    default void close() {}
}
