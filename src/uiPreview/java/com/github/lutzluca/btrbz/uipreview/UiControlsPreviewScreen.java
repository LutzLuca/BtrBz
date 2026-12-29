package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiCheckbox;
import com.github.lutzluca.btrbz.core.ui.kit.UiDivider;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiIconView;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitLegendToggle;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiNode;
import com.github.lutzluca.btrbz.core.ui.kit.UiProgressBar;
import com.github.lutzluca.btrbz.core.ui.kit.UiScreen;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiSlider;
import com.github.lutzluca.btrbz.core.ui.kit.UiSurface;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.style.UiIcons;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.List;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Interactive gallery of shared UI kit controls for Storybook and visual captures. */
final class UiControlsPreviewScreen extends UiScreen {
    private final @Nullable Screen parent;
    private String activeTab = "History";
    private String activeRange = "1W";
    private String activeSide = "Buy orders";
    private boolean showBuy = true;
    private boolean showSell = true;
    private boolean showVolume;
    private boolean checkboxEnabled = true;
    private double sliderValue = 75.0;

    UiControlsPreviewScreen(@Nullable Screen parent) {
        super(Component.literal("UI Controls"));
        this.parent = parent;
    }

    @Override
    protected void build(UiFlow root) {
        var colors = UiTokens.colors();
        root.alignment(UiAlign.Horizontal.CENTER, UiAlign.Vertical.CENTER);
        root.surface(UiSurface.flat(colors.scrim()));

        var panel = UiFlow.vertical(UiSizing.fixed(480), UiSizing.content())
            .padding(UiInsets.of(14))
            .gap(10);
        panel.surface(UiKitSurfaces.defaultPanel());

        var heading = row(
            new UiLabel(Component.literal("Shared UI Controls").withStyle(UiStyles.heading()), colors.textPrimary()),
            UiFlow.spacer(),
            UiKitButton.subtleWithIcon(UiIcons.SEARCH, 9, "Search", () -> {}),
            UiKitButton.close(Component.literal("Close"), this::onClose));
        panel.child(heading);
        panel.child(new UiDivider());

        panel.child(section("Navigation and toolbar hierarchy",
            row(
                UiKitSegmentedControl.tabs(
                    List.of(Segment.of("Order book", "Order book"), Segment.of("History", "History")),
                    this.activeTab,
                    value -> this.activeTab = value),
                UiFlow.spacer(),
                UiKitButton.subtle("Options", () -> {}),
                UiKitButton.subtleIcon(UiIcons.REFRESH, 10, Component.literal("Refresh"), () -> {})),
            row(
                UiKitSegmentedControl.content(
                    List.of(
                        Segment.of("1H", "1H"),
                        Segment.of("1D", "1D"),
                        Segment.of("1W", "1W"),
                        Segment.of("1M", "1M")),
                    this.activeRange,
                    value -> this.activeRange = value),
                UiFlow.spacer(),
                new UiKitLegendToggle("Buy orders", colors::buyOrder, this.showBuy,
                    value -> this.showBuy = value),
                new UiKitLegendToggle("Sell offers", colors::sellOffer, this.showSell,
                    value -> this.showSell = value),
                new UiKitLegendToggle("Volume", colors::accent, this.showVolume,
                    value -> this.showVolume = value))));

        panel.child(section("Full-width segmented control",
            UiKitSegmentedControl.fill(
                List.of(
                    Segment.of("Buy orders", "Buy orders", Component.literal("Highest bids (instant sell)")),
                    Segment.of("Sell offers", "Sell offers", Component.literal("Lowest asks (instant buy)"))),
                this.activeSide,
                value -> this.activeSide = value)));

        panel.child(section("Button emphasis levels & toggles",
            row(
                UiKitButton.primary("Primary", () -> {}),
                UiKitButton.primary("Disabled", () -> {}).active(false),
                UiKitButton.text("Standard", () -> {}),
                UiKitButton.text("Selected", () -> {}).selected(true),
                UiKitButton.toggle("Toggle On", true, () -> {}),
                UiKitButton.toggle("Toggle Off", false, () -> {}),
                UiKitButton.subtle("Subtle", () -> {}))));

        panel.child(section("Unified pixel-mask chrome & status icons",
            row(
                UiIconView.tinted(UiIcons.WIDGET_LAYOUT, 11, 16, colors::accent),
                UiIconView.tinted(UiIcons.BELL, 9, 16, colors::textPrimary),
                UiIconView.tinted(UiIcons.SEARCH, 9, 16, colors::textPrimary),
                UiIconView.tinted(UiIcons.REFRESH, 9, 16, colors::textPrimary),
                UiIconView.tinted(UiIcons.HELP, 9, 16, colors::textSecondary),
                UiIconView.tinted(UiIcons.EDIT, 9, 16, colors::textPrimary),
                UiIconView.tinted(UiIcons.EYE, 9, 16, colors::textPrimary),
                UiIconView.tinted(UiIcons.EYE_OFF, 9, 16, colors::textMuted),
                UiIconView.tinted(UiIcons.CLIPBOARD, 7, 16, colors::accent),
                UiIconView.tinted(UiIcons.EXTERNAL_LINK, 7, 16, colors::textSecondary),
                UiIconView.tinted(UiIcons.ARROW_LEFT, 7, 16, colors::textPrimary),
                UiIconView.tinted(UiIcons.ARROW_RIGHT, 7, 16, colors::textPrimary),
                UiIconView.tinted(UiIcons.MARKER_RIGHT, 7, 16, colors::matched),
                UiIconView.tinted(UiIcons.INSTANT, 7, 16, colors::textSecondary),
                UiIconView.of(UiIcons.STATUS_BEST, 9),
                UiIconView.of(UiIcons.STATUS_MATCHED, 9),
                UiIconView.of(UiIcons.STATUS_UNDERCUT, 9),
                UiIconView.of(UiIcons.STATUS_UNKNOWN, 9))));

        var slider = new UiSlider(0, 100, 5, this.sliderValue,
            value -> Component.literal("Threshold " + Math.round(value) + "%"),
            value -> this.sliderValue = value);
        var checkbox = new UiCheckbox(Component.literal("Show instant action markers"), this.checkboxEnabled,
            value -> this.checkboxEnabled = value);
        var bar = new UiProgressBar(4).progress(0.75).fillColor(colors.warning());
        panel.child(section("Form controls & progress",
            checkbox,
            slider,
            bar,
            new UiTextBox("Search items by name")));

        root.child(panel);
    }

    private static UiFlow row(UiNode... children) {
        var row = UiFlow.horizontal(UiSizing.fill(100), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(6);
        for (var child : children) {
            row.child(child);
        }
        return row;
    }

    private static UiFlow section(String title, UiNode... children) {
        var box = UiFlow.vertical(UiSizing.fill(100), UiSizing.content()).gap(5);
        box.child(new UiLabel(Component.literal(title), UiTokens.colors().textMuted()));
        for (var child : children) {
            box.child(child);
        }
        return box;
    }

    @Override
    public void onClose() {
        GameUtils.setScreen(this.parent);
    }
}
