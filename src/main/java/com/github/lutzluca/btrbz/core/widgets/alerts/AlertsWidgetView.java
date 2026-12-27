package com.github.lutzluca.btrbz.core.widgets.alerts;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.alert.AlertNotice;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiItem;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.alerts.AlertsWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

final class AlertsWidgetView implements WidgetView<AlertsWidgetData.Snapshot, AlertsWidgetConfig, Action> {
    private static final int MAX_ROWS = 3;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd MMM, HH:mm", Locale.ENGLISH)
        .withZone(ZoneId.systemDefault());
    private final UiFlow root = BazaarUi.panel(1);

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        AlertsWidgetData.Snapshot data,
        AlertsWidgetConfig config,
        WidgetSession session,
        Consumer<Action> actions
    ) {
        var font = Minecraft.getInstance().font;
        var label = Component.literal("Alerts").withStyle(UiStyles.heading())
            .append(Component.literal(" " + data.entries().size()).withStyle(UiStyles.muted()));
        int headerWidth = 14 + 3 + 7 + 4 + font.width(label) + 10;
        int width = config.collapsed
            ? headerWidth
            : Math.max(headerWidth, Math.max(100, config.contentWidth));
        this.root.horizontalSizing(UiSizing.fixed(width));

        var children = new ArrayList<UiNode>();
        var header = BazaarUi.line();
        header.child(UiKitButton.compactIcon(
            config.collapsed ? UiIcons.CHEVRON_RIGHT : UiIcons.CHEVRON_DOWN,
            7,
            Component.literal(config.collapsed ? "Expand alerts" : "Collapse alerts"),
            () -> actions.accept(new Action.Toggle())));
        header.child(UiKitButton.compactIcon(
            UiIcons.BELL,
            7,
            label,
            Component.literal("Open Inbox"),
            () -> actions.accept(new Action.Inbox())));
        children.add(header);

        if (!config.collapsed) {
            for (var entry : data.entries().stream().limit(MAX_ROWS).toList()) {
                var name = UiStyles.productName(entry.nativeName(), false);
                var condition = AlertNotice.conditionText(entry.condition());
                var line = BazaarUi.line();
                boolean current = session.inBazaarMenu(BazaarMenuType.Item)
                    && session.product().map(product -> product.productId().equals(entry.productId()))
                        .orElse(false);
                boolean canOpen = entry.canTradeOnBazaar() && data.remoteAccessAvailable() && !current;
                var item = new Link(
                    width - 17,
                    canOpen ? () -> actions.accept(new Action.Open(entry.id())) : null);
                item.gap(3);
                item.child(new UiItem(entry.stack(), 12));
                item.child(new Text(name, width - 32));
                item.tooltip(WidgetTooltips.wrapped(tooltip(
                    entry, name, condition, current, data.remoteAccessAvailable())));
                if (current) {
                    item.surface((graphics, node) -> graphics.fill(
                        node.x(), node.y(), node.x() + node.width(), node.y() + node.height(),
                        UiTokens.colors().rowSelected()));
                }
                line.child(item);

                var dismiss = UiKitButton.compactIcon(
                    UiIcons.CHECK,
                    7,
                    Component.literal("Dismiss alert. Move to History and stop reminders."),
                    () -> actions.accept(new Action.Dismiss(entry.id())));
                dismiss.tooltip(WidgetTooltips.wrapped(List.of(
                    Component.literal("Dismiss alert for ").append(name),
                    condition,
                    Component.literal("Move to History and stop reminders"))));
                line.child(dismiss);
                children.add(line);
            }

            if (data.entries().size() > MAX_ROWS) {
                var more = new Link(width, () -> actions.accept(new Action.Inbox()));
                more.child(new Text(Component.literal("+" + (data.entries().size() - MAX_ROWS) + " more")
                    .withStyle(UiStyles.muted()), width));
                more.tooltip(Component.literal("Open all pending alerts in Inbox"));
                children.add(more);
            }
        }

        this.root.setChildren(children);
    }

    private static List<Component> tooltip(
        AlertsWidgetData.Entry entry,
        Component name,
        Component condition,
        boolean current,
        boolean remoteAccessAvailable
    ) {
        var lines = new ArrayList<Component>();
        lines.add(name);
        lines.add(condition);
        lines.add(entry.currentObservation().map(value -> AlertNotice.currentText(entry.condition(), value))
            .orElseGet(() -> Component.literal("Data unavailable").withStyle(UiStyles.muted())));
        lines.add(Component.literal("Triggered " + TIME.format(Instant.ofEpochMilli(entry.reachedAt())))
            .withStyle(UiStyles.muted()));
        lines.add(AlertNotice.triggeredText(entry.observation()));
        if (current) {
            lines.add(Component.literal("Currently open in the Bazaar").withStyle(UiStyles.muted()));
        } else if (!entry.canTradeOnBazaar()) {
            lines.add(Component.literal("Unavailable on this profile mode").withStyle(UiStyles.muted()));
        } else if (!remoteAccessAvailable) {
            lines.add(Component.literal("Requires an active Booster Cookie to open via /bz")
                .withStyle(UiStyles.muted()));
        } else {
            lines.add(Component.literal("Click to open in the Bazaar").withStyle(UiStyles.action()));
        }
        return lines;
    }

    private static final class Link extends UiFlow {
        private final @Nullable Runnable action;

        private Link(int width, @Nullable Runnable action) {
            super(Axis.HORIZONTAL, UiSizing.fixed(Math.max(1, width)), UiSizing.fixed(14));
            this.action = action;
            this.verticalAlignment(UiAlign.Vertical.CENTER);
            if (action != null) {
                this.cursor(CursorTypes.POINTING_HAND);
            }
        }

        @Override
        public boolean canFocus() {
            return this.action != null;
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (this.action != null && InputCompat.isPrimaryClick(event)) {
                this.action.run();
                return true;
            }
            return false;
        }

        @Override
        public boolean onKeyPress(KeyEvent event) {
            if (this.action != null && InputCompat.isConfirmKey(event)) {
                this.action.run();
                return true;
            }
            return false;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (this.action != null && (this.isInBoundingBox(mouseX, mouseY) || this.isFocused())) {
                graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowHover());
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
        }
    }

    private static final class Text extends UiNode {
        private final FormattedCharSequence text;
        private final TextCompat.RetainedLine retained = new TextCompat.RetainedLine();

        private Text(Component text, int width) {
            this.text = UiText.ellipsize(text, Math.max(1, width));
            this.sizing(UiSizing.fixed(Math.max(1, width)), UiSizing.fixed(14));
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            var font = Minecraft.getInstance().font;
            this.retained.draw(graphics, font, this.text,
                this.x, this.y + (this.height - font.lineHeight) / 2,
                UiTokens.colors().textPrimary(), false);
        }
    }
}
