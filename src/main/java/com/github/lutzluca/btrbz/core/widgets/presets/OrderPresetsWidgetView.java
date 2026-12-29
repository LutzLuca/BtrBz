package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarOrderRowComponent;
import com.github.lutzluca.btrbz.core.widgets.ui.BazaarUi;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetChrome;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetLayoutTokens;
import com.github.lutzluca.btrbz.core.widgets.ui.WidgetTooltips;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

final class OrderPresetsWidgetView
    implements WidgetView<OrderPresetsWidgetData.Snapshot, OrderPresetsWidgetConfig, Action> {
    private static final int ROW_HEIGHT = 15;
    private static final int HEADER_HEIGHT = 13;
    private static final int PICKER_ARROW_SIZE = 5;
    private static final int PICKER_ARROW_RESERVATION = PICKER_ARROW_SIZE + 4;

    private final UiFlow root = BazaarUi.panel(1);
    private final UiFlow expandedHeaderRow = UiFlow.horizontal(UiSizing.fill(100), UiSizing.fixed(HEADER_HEIGHT))
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final HeaderToggle header;
    private final UiLabel headerLabel = new UiLabel(
        Component.literal("Presets").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());
    private final UiIconView headerArrow = UiIconView.tinted(
        UiIcons.TRIANGLE_DOWN,
        PICKER_ARROW_SIZE,
        PICKER_ARROW_SIZE,
        () -> UiTokens.colors().textMuted());

    private final UiFlow collapsedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel collapsedLabel = new UiLabel(
        Component.literal("Presets").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());

    private final UiKeyedList<String, BazaarOrderRowComponent.BazaarRow, BazaarOrderRowComponent> list;

    private Runnable toggleAction = () -> {};
    private Runnable onToggleCollapse = () -> {};

    OrderPresetsWidgetView() {
        this.list = new UiKeyedList<>(ROW_HEIGHT, WidgetLayoutTokens.LIST_GAP, true);
        this.root.gap(WidgetLayoutTokens.SECTION_GAP);

        this.headerArrow.sizing(UiSizing.fixed(PICKER_ARROW_SIZE), UiSizing.fixed(WidgetChrome.COLLAPSE_TOGGLE_HEIGHT));

        this.header = new HeaderToggle(() -> this.toggleAction.run());
        this.header.verticalAlignment(UiAlign.Vertical.CENTER);
        this.header.gap(2);
        this.header.child(this.headerLabel);
        this.header.child(UiFlow.spacer());
        this.header.child(this.headerArrow);

        this.expandedHeaderRow.child(WidgetChrome.collapseToggle("Presets", () -> this.onToggleCollapse.run()));
        this.expandedHeaderRow.child(this.header);

        this.collapsedHeader.child(WidgetChrome.expandIcon());
        this.collapsedHeader.child(this.collapsedLabel);

        this.root.setChildren(List.of(this.expandedHeaderRow, this.list));
    }

    @Override
    public UiNode root() {
        return this.root;
    }

    @Override
    public void update(
        OrderPresetsWidgetData.Snapshot data,
        OrderPresetsWidgetConfig config,
        WidgetSession session,
        Consumer<Action> actions
    ) {
        boolean hasCustomGroups = data.availableSets().size() > 1;
        boolean pickerAllowed = data.canAssign() && data.productId() != null && hasCustomGroups;
        boolean selectingSet = pickerAllowed && data.selectingSet();
        boolean unverified = data.scope() instanceof ProfileConfig.Scope.Unverified;
        this.toggleAction = pickerAllowed ? () -> actions.accept(new Action.ToggleSetPicker()) : () -> {};

        this.root.horizontalSizing(UiSizing.fixed(config.contentWidth));

        var font = Minecraft.getInstance().font;
        int remainingWidth = Math.max(12, config.contentWidth - WidgetChrome.COLLAPSE_TOGGLE_RESERVATION);
        int arrowReserve = pickerAllowed ? PICKER_ARROW_RESERVATION : 0;
        int maxTitleWidth = Math.max(12, remainingWidth - arrowReserve);

        String rawTitle;
        Style titleStyle;
        if (!hasCustomGroups) {
            rawTitle = "Presets";
            titleStyle = UiStyles.heading();
        } else if (selectingSet) {
            rawTitle = "Groups";
            titleStyle = UiStyles.action();
        } else if (unverified) {
            rawTitle = data.activeSetName();
            titleStyle = UiStyles.muted();
        } else {
            rawTitle = data.activeSetName();
            titleStyle = data.activeSetId() != null ? UiStyles.action() : UiStyles.heading();
        }

        String displayTitle = rawTitle;
        if (!hasCustomGroups
            && font.width(Component.literal(rawTitle).withStyle(titleStyle)) > maxTitleWidth) {
            displayTitle = "Qty";
        }
        this.headerLabel.text(Component.literal(displayTitle).withStyle(titleStyle)).maxWidth(maxTitleWidth);
        this.headerArrow.icon(selectingSet ? UiIcons.TRIANGLE_UP : UiIcons.TRIANGLE_DOWN).visible(pickerAllowed);
        this.header.interactive(pickerAllowed);

        var presetsHeading = Component.literal("Presets").withStyle(UiStyles.heading());
        var collapsedText = font.width(presetsHeading) <= remainingWidth
            ? presetsHeading
            : Component.literal("Qty").withStyle(UiStyles.heading());
        this.collapsedLabel.text(collapsedText).maxWidth(remainingWidth);

        if (!hasCustomGroups) {
            this.header.tooltip(WidgetTooltips.wrapped(
                "Create item-specific quantity groups in Widget Manager or /btrbz preset."));
        } else if (unverified) {
            this.header.tooltip(WidgetTooltips.wrapped(
                "Preset group: " + data.activeSetName()
                    + ". Confirm your SkyBlock profile (/profileid) to change item preset groups."));
        } else if (pickerAllowed) {
            String activePreview = formatVolumesPreview(findActiveVolumes(data));
            this.header.tooltip(WidgetTooltips.wrapped(List.of(
                Component.literal("Group: " + data.activeSetName()).withStyle(UiStyles.heading()),
                Component.literal(activePreview).withStyle(UiStyles.muted()),
                Component.literal(selectingSet
                    ? "Click to close group picker"
                    : "Click to switch preset group for this item").withStyle(UiStyles.action()))));
        } else {
            this.header.tooltip(WidgetTooltips.wrapped(
                "Group: " + data.activeSetName() + ". Open a Bazaar item to assign a preset group."));
        }

        var rows = selectingSet
            ? buildSetPickerRows(data, actions)
            : buildPresetRows(data, config, actions);

        int height = WidgetLayoutTokens.listViewportHeight(
            ROW_HEIGHT, Math.min(config.visibleRows, Math.max(1, rows.size())));
        boolean reserveScrollbarSpace = WidgetLayoutTokens.requiresScrollbar(ROW_HEIGHT, rows.size(), height);

        this.list.reconcile(
            rows,
            BazaarOrderRowComponent.BazaarRow::id,
            (row, _) -> new BazaarOrderRowComponent(this.list, row, true, ROW_HEIGHT, reserveScrollbarSpace),
            (row, item, _) -> row.update(item, true, ROW_HEIGHT, reserveScrollbarSpace),
            height,
            true);
    }

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.onToggleCollapse = onToggleCollapse;
        this.root.setChildren(collapsed
            ? List.of(this.collapsedHeader)
            : List.of(this.expandedHeaderRow, this.list));
    }

    private static List<Integer> findActiveVolumes(OrderPresetsWidgetData.Snapshot data) {
        for (var option : data.availableSets()) {
            if (Objects.equals(option.setId(), data.activeSetId())) {
                return option.volumes();
            }
        }
        return List.of();
    }

    private static String formatVolumesPreview(List<Integer> volumes) {
        if (volumes == null || volumes.isEmpty()) {
            return "Max & Clipboard only";
        }
        return volumes.stream()
            .map(BazaarWidgetViewData::formatInt)
            .collect(Collectors.joining(", "));
    }

    private static List<BazaarOrderRowComponent.BazaarRow> buildSetPickerRows(
        OrderPresetsWidgetData.Snapshot data,
        Consumer<Action> actions
    ) {
        var rows = new ArrayList<BazaarOrderRowComponent.BazaarRow>();
        String productId = data.productId();
        if (productId == null) {
            return rows;
        }
        for (var option : data.availableSets()) {
            boolean active = Objects.equals(data.activeSetId(), option.setId());
            String id = option.setId() == null ? "set-default" : "set-custom-" + option.setId();
            var style = active ? UiStyles.action() : UiStyles.label();
            String label = active ? "✓ " + option.name() : option.name();
            String actionNote = active
                ? "Currently active (click to close)"
                : option.setId() == null
                    ? "Return this item to Default"
                    : "Assign '" + option.name() + "' to this item";
            var tooltip = List.<Component>of(
                Component.literal(option.name()).withStyle(UiStyles.heading()),
                Component.literal(formatVolumesPreview(option.volumes())).withStyle(UiStyles.muted()),
                Component.literal(actionNote).withStyle(active ? UiStyles.muted() : UiStyles.action()));
            rows.add(new BazaarOrderRowComponent.BazaarRow(
                id,
                Component.literal(label).withStyle(style),
                "",
                "",
                UiTokens.colors().textMuted(),
                0,
                tooltip,
                _ -> actions.accept(new Action.Assign(productId, data.scope(), option.setId())),
                false,
                0));
        }
        return rows;
    }

    private static List<BazaarOrderRowComponent.BazaarRow> buildPresetRows(
        OrderPresetsWidgetData.Snapshot data,
        OrderPresetsWidgetConfig config,
        Consumer<Action> actions
    ) {
        var rows = new ArrayList<BazaarOrderRowComponent.BazaarRow>();

        for (var preset : data.presets()) {
            if (preset.preset() instanceof OrderPreset.Clipboard && !config.clipboard) {
                continue;
            }

            if (!preset.available() && !config.showDisabled) {
                continue;
            }

            List<Component> tooltip = !preset.tooltip().isBlank()
                ? List.of(Component.literal(preset.tooltip()))
                : List.of();

            Consumer<Boolean> click = preset.available()
                ? _ -> actions.accept(new Action.Apply(preset.preset()))
                : null;

            var labelStyle = presetStyle(preset);

            rows.add(new BazaarOrderRowComponent.BazaarRow(
                rowId(preset),
                Component.literal(preset.label()).withStyle(labelStyle),
                "",
                "",
                UiTokens.colors().textMuted(),
                0,
                tooltip,
                click,
                false,
                0));
        }

        return rows;
    }

    private static Style presetStyle(OrderPresetsWidgetData.Preset preset) {
        if (!preset.available()) {
            return UiStyles.muted();
        }
        return switch (preset.preset()) {
            case OrderPreset.Maximum _ -> UiStyles.money();
            case OrderPreset.Clipboard _ -> UiStyles.action();
            case OrderPreset.Fixed _ -> UiStyles.quantity();
        };
    }

    private static String rowId(OrderPresetsWidgetData.Preset preset) {
        return switch (preset.preset()) {
            case OrderPreset.Maximum _ -> "maximum";
            case OrderPreset.Clipboard _ -> "clipboard";
            case OrderPreset.Fixed fixed -> "fixed-" + fixed.amount();
        };
    }

    private static final class HeaderToggle extends UiFlow {
        private final Runnable onToggle;
        private boolean interactive;

        private HeaderToggle(Runnable onToggle) {
            super(Axis.HORIZONTAL, UiSizing.expand(100), UiSizing.fixed(HEADER_HEIGHT));
            this.onToggle = onToggle;
        }

        void interactive(boolean interactive) {
            this.interactive = interactive;
            this.cursor(interactive ? CursorTypes.POINTING_HAND : null);
        }

        @Override
        public boolean canFocus() {
            return this.interactive;
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (this.interactive && InputCompat.isPrimaryClick(event)) {
                this.onToggle.run();
                return true;
            }
            return false;
        }

        @Override
        public boolean onKeyPress(KeyEvent event) {
            if (this.interactive && InputCompat.isConfirmKey(event)) {
                this.onToggle.run();
                return true;
            }
            return false;
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (this.interactive && (this.isInBoundingBox(mouseX, mouseY) || this.isFocused())) {
                graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, UiTokens.colors().rowHover());
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
        }
    }
}
