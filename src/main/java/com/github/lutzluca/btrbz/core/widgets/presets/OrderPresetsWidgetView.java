package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.compat.mc.InputCompat;
import com.github.lutzluca.btrbz.compat.mc.TextCompat;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.ui.TextRenderRevision;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiText;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKeyedList;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiDrawableIcon;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.core.widgets.WidgetView;
import com.github.lutzluca.btrbz.core.widgets.data.BazaarWidgetViewData;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsWidgetDefinition.Action;
import com.github.lutzluca.btrbz.core.widgets.session.WidgetSession;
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
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

final class OrderPresetsWidgetView
    implements WidgetView<OrderPresetsWidgetData.Snapshot, OrderPresetsWidgetConfig, Action> {
    private static final int ROW_HEIGHT = 15;
    private static final int ROW_GAP = 2;
    private static final int HEADER_HEIGHT = 14;
    private static final int PICKER_ARROW_SIZE = 5;
    private static final int PICKER_ARROW_RESERVATION = PICKER_ARROW_SIZE + 8;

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
        () -> UiTokens.colors().textSecondary());

    private final UiFlow collapsedHeader = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
        .verticalAlignment(UiAlign.Vertical.CENTER)
        .gap(WidgetChrome.COLLAPSE_TOGGLE_GAP);
    private final UiLabel collapsedLabel = new UiLabel(
        Component.literal("Presets").withStyle(UiStyles.heading()),
        UiTokens.colors().textPrimary());

    private final UiKeyedList<String, PresetEntry, PresetRowComponent> list;
    private final UiWrappedLabel emptyHint = new UiWrappedLabel(
        Component.literal("No usable presets"),
        UiTokens.colors().textMuted());
    private boolean hasRows = true;

    private Runnable toggleAction = () -> {};
    private Runnable onToggleCollapse = () -> {};

    OrderPresetsWidgetView() {
        this.list = new UiKeyedList<>(ROW_HEIGHT, ROW_GAP, true);
        this.root.gap(WidgetLayoutTokens.SECTION_GAP);

        this.headerArrow.sizing(UiSizing.fixed(PICKER_ARROW_SIZE), UiSizing.fixed(HEADER_HEIGHT));

        this.header = new HeaderToggle(() -> this.toggleAction.run());
        this.header.verticalAlignment(UiAlign.Vertical.CENTER);
        this.header.padding(UiInsets.both(3, 0));
        this.header.gap(2);
        this.header.child(this.headerLabel);
        this.header.child(UiFlow.spacer());
        this.header.child(this.headerArrow);

        this.expandedHeaderRow.child(WidgetChrome.collapseToggle("Presets", () -> this.onToggleCollapse.run()));
        this.expandedHeaderRow.child(this.header);

        this.collapsedHeader.child(WidgetChrome.expandToggle("Presets", () -> this.onToggleCollapse.run()));
        this.collapsedHeader.child(this.collapsedLabel);

        this.emptyHint.margins(UiInsets.both(2, 2));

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
        int arrowReserve = pickerAllowed ? PICKER_ARROW_RESERVATION : 4;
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

        String collapsedRaw = hasCustomGroups && data.activeSetId() != null ? data.activeSetName() : "Presets";
        var collapsedStyle = hasCustomGroups && data.activeSetId() != null ? UiStyles.action() : UiStyles.heading();
        var collapsedCandidate = Component.literal(collapsedRaw).withStyle(collapsedStyle);
        var collapsedText = !hasCustomGroups && font.width(collapsedCandidate) > remainingWidth
            ? Component.literal("Qty").withStyle(UiStyles.heading())
            : collapsedCandidate;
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
        this.hasRows = !rows.isEmpty();

        if (this.hasRows) {
            int height = WidgetLayoutTokens.listViewportHeight(
                ROW_HEIGHT, Math.min(config.visibleRows, rows.size()));
            boolean reserveScrollbarSpace = WidgetLayoutTokens.requiresScrollbar(ROW_HEIGHT, rows.size(), height);

            this.list.reconcile(
                rows,
                PresetEntry::id,
                (row, _) -> new PresetRowComponent(this.list, row, reserveScrollbarSpace),
                (row, item, _) -> row.update(item, reserveScrollbarSpace),
                height,
                true);
        }
    }

    @Override
    public void updateCollapsed(boolean collapsed, Runnable onToggleCollapse) {
        this.onToggleCollapse = onToggleCollapse;
        if (collapsed) {
            this.root.setChildren(List.of(this.collapsedHeader));
        } else if (this.hasRows) {
            this.root.setChildren(List.of(this.expandedHeaderRow, this.list));
        } else {
            this.root.setChildren(List.of(this.expandedHeaderRow, this.emptyHint));
        }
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

    private static List<PresetEntry> buildSetPickerRows(
        OrderPresetsWidgetData.Snapshot data,
        Consumer<Action> actions
    ) {
        var rows = new ArrayList<PresetEntry>();
        String productId = data.productId();
        if (productId == null) {
            return rows;
        }
        for (var option : data.availableSets()) {
            boolean active = Objects.equals(data.activeSetId(), option.setId());
            String id = option.setId() == null ? "set-default" : "set-custom-" + option.setId();
            var style = active ? UiStyles.action() : UiStyles.label();
            String actionNote = active
                ? "Currently active (click to close)"
                : option.setId() == null
                    ? "Return this item to Default"
                    : "Assign '" + option.name() + "' to this item";
            var tooltip = List.<Component>of(
                Component.literal(option.name()).withStyle(UiStyles.heading()),
                Component.literal(formatVolumesPreview(option.volumes())).withStyle(UiStyles.muted()),
                Component.literal(actionNote).withStyle(active ? UiStyles.muted() : UiStyles.action()));
            rows.add(new PresetEntry(
                id,
                Component.literal(option.name()).withStyle(style),
                PresetKind.GroupOption,
                active ? UiIcons.CHECK : null,
                UiTokens.colors().accent(),
                true,
                active,
                tooltip,
                () -> actions.accept(new Action.Assign(productId, data.scope(), option.setId()))));
        }
        return rows;
    }

    private static List<PresetEntry> buildPresetRows(
        OrderPresetsWidgetData.Snapshot data,
        OrderPresetsWidgetConfig config,
        Consumer<Action> actions
    ) {
        var rows = new ArrayList<PresetEntry>();
        var colors = UiTokens.colors();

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

            Runnable click = preset.available()
                ? () -> actions.accept(new Action.Apply(preset.preset()))
                : null;

            var kind = presetKind(preset);
            var labelStyle = presetStyle(preset);
            UiDrawableIcon leadingIcon = switch (kind) {
                case Maximum -> UiIcons.MAX_CAP;
                case Clipboard -> UiIcons.CLIPBOARD;
                default -> null;
            };
            int iconColor = !preset.available()
                ? colors.textMuted()
                : kind == PresetKind.Clipboard ? colors.matched() : colors.sellOffer();

            rows.add(new PresetEntry(
                rowId(preset),
                Component.literal(preset.label()).withStyle(labelStyle),
                kind,
                leadingIcon,
                iconColor,
                preset.available(),
                false,
                tooltip,
                click));
        }

        return rows;
    }

    private static PresetKind presetKind(OrderPresetsWidgetData.Preset preset) {
        return switch (preset.preset()) {
            case OrderPreset.Maximum _ -> PresetKind.Maximum;
            case OrderPreset.Clipboard _ -> PresetKind.Clipboard;
            case OrderPreset.Fixed _ -> PresetKind.Fixed;
        };
    }

    private static Style presetStyle(OrderPresetsWidgetData.Preset preset) {
        if (!preset.available()) {
            return UiStyles.muted();
        }
        return switch (preset.preset()) {
            case OrderPreset.Maximum _ -> UiStyles.color(UiTokens.colors().sellOffer());
            case OrderPreset.Clipboard _ -> UiStyles.color(UiTokens.colors().matched());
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

    private enum PresetKind {
        Maximum,
        Clipboard,
        Fixed,
        GroupOption
    }

    private record PresetEntry(
        String id,
        Component label,
        PresetKind kind,
        @Nullable UiDrawableIcon leadingIcon,
        int iconColor,
        boolean enabled,
        boolean selected,
        List<Component> tooltip,
        @Nullable Runnable onClick
    ) {}

    private static final class PresetRowComponent extends UiNode {
        private static final int ICON_SIZE = 7;
        private static final int ICON_GAP = 3;

        private final UiKeyedList<String, PresetEntry, PresetRowComponent> list;
        private final TextCompat.RetainedLine retained = new TextCompat.RetainedLine();
        private PresetEntry entry;
        private boolean reserveScrollbarSpace;
        private @Nullable FormattedCharSequence cachedLabel;
        private int cachedWidth = -1;
        private long cachedRevision = -1;

        private PresetRowComponent(
            UiKeyedList<String, PresetEntry, PresetRowComponent> list,
            PresetEntry entry,
            boolean reserveScrollbarSpace
        ) {
            this.list = list;
            this.sizing(UiSizing.fill(100), UiSizing.fixed(ROW_HEIGHT));
            this.update(entry, reserveScrollbarSpace);
        }

        private void update(PresetEntry entry, boolean reserveScrollbarSpace) {
            boolean changed = this.entry == null
                || !this.entry.label().equals(entry.label())
                || this.entry.leadingIcon() != entry.leadingIcon()
                || this.reserveScrollbarSpace != reserveScrollbarSpace;
            this.entry = entry;
            this.reserveScrollbarSpace = reserveScrollbarSpace;
            this.cursor(entry.onClick() != null ? CursorTypes.POINTING_HAND : null);
            this.tooltip(entry.tooltip().isEmpty() ? List.of() : WidgetTooltips.wrapped(entry.tooltip()));
            if (changed) {
                this.cachedLabel = null;
            }
        }

        @Override
        public boolean onMouseDown(MouseButtonEvent event, boolean doubled) {
            if (this.entry.onClick() != null && InputCompat.isPrimaryClick(event) && !this.list.scrollbarCaptured()) {
                this.entry.onClick().run();
                return true;
            }
            return false;
        }

        @Override
        public boolean shouldDrawTooltip(double mouseX, double mouseY) {
            return !this.list.scrollbarCaptured() && super.shouldDrawTooltip(mouseX, mouseY);
        }

        @Override
        public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float delta) {
            if (!this.visible) {
                return;
            }
            var colors = UiTokens.colors();
            int rightMargin = this.reserveScrollbarSpace
                ? WidgetLayoutTokens.SCROLLBAR_THICKNESS + WidgetLayoutTokens.SCROLLBAR_CONTENT_GAP : 0;
            int boxW = Math.max(1, this.width - rightMargin);
            boolean hovered = this.entry.onClick() != null
                && !this.list.scrollbarCaptured()
                && this.isInBoundingBox(mouseX, mouseY);

            int accent = switch (this.entry.kind()) {
                case Maximum -> colors.sellOffer();
                case Clipboard -> colors.matched();
                default -> 0;
            };
            int fill;
            int border;
            if (!this.entry.enabled()) {
                fill = colors.surfaceDisabled();
                border = colors.borderSubtle();
            } else if (this.entry.selected()) {
                fill = colors.surfaceSelected();
                border = colors.accent();
            } else if (accent != 0) {
                fill = UiTokens.withAlpha(accent, hovered ? 0.22 : 0.12);
                border = UiTokens.withAlpha(accent, hovered ? 0.72 : 0.42);
            } else {
                fill = hovered ? colors.surfaceHover() : colors.surfaceRaised();
                border = hovered ? colors.borderHover() : colors.borderSubtle();
            }

            UiKitSurfaces.drawBorderedRoundedRect(graphics, this.x, this.y, boxW, this.height, fill, border, 2);
            if (accent != 0 && this.entry.enabled()) {
                graphics.fill(this.x + 1, this.y + 2, this.x + 3, this.y + this.height - 2, accent);
            }

            var font = Minecraft.getInstance().font;
            boolean hasIcon = this.entry.leadingIcon() != null;
            int padLeft = accent != 0 && this.entry.enabled() ? 6 : 4;
            int padRight = 4;
            int iconReserve = hasIcon ? ICON_SIZE + ICON_GAP : 0;
            int available = Math.max(1, boxW - padLeft - padRight - iconReserve);
            long revision = TextRenderRevision.current();
            if (this.cachedLabel == null || this.cachedWidth != available || this.cachedRevision != revision) {
                this.cachedLabel = UiText.ellipsize(this.entry.label(), available);
                this.cachedWidth = available;
                this.cachedRevision = revision;
            }
            int labelWidth = font.width(this.cachedLabel);
            int contentWidth = iconReserve + labelWidth;
            boolean centered = this.entry.kind() != PresetKind.GroupOption;
            int startX = centered
                ? Math.max(this.x + padLeft, this.x + (boxW - contentWidth) / 2)
                : this.x + padLeft;

            int textLeft = startX;
            if (hasIcon) {
                int iconY = this.y + (this.height - ICON_SIZE) / 2;
                this.entry.leadingIcon().draw(graphics, startX, iconY, ICON_SIZE, this.entry.iconColor());
                textLeft += ICON_SIZE + ICON_GAP;
            }
            int textY = this.y + (this.height - font.lineHeight) / 2;
            int color = this.entry.enabled() ? colors.textPrimary() : colors.textDisabled();
            this.retained.draw(graphics, font, this.cachedLabel, textLeft, textY, color, false);
        }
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
            if (this.interactive) {
                var colors = UiTokens.colors();
                boolean active = this.isInBoundingBox(mouseX, mouseY) || this.isFocused();
                int fill = active ? colors.surfaceHover() : colors.surfaceRaised();
                int border = active ? colors.borderHover() : colors.border();
                UiKitSurfaces.drawBorderedRoundedRect(
                    graphics, this.x, this.y, this.width, this.height, fill, border, 2);
            }
            super.draw(graphics, mouseX, mouseY, partialTick, delta);
        }
    }
}
