package com.github.lutzluca.btrbz.uipreview;

import com.github.lutzluca.btrbz.Assets;
import com.github.lutzluca.btrbz.core.ui.UiButton;
import com.github.lutzluca.btrbz.core.ui.UiComponents;
import com.github.lutzluca.btrbz.core.ui.UiLegendToggle;
import com.github.lutzluca.btrbz.core.ui.UiSegmentedControl;
import com.github.lutzluca.btrbz.core.ui.UiSegmentedControl.Segment;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.UiSurfaces;
import com.github.lutzluca.btrbz.utils.GameUtils;
import io.wispforest.owo.ui.base.BaseOwoScreen;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.HorizontalAlignment;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.Surface;
import io.wispforest.owo.ui.core.UIComponent;
import io.wispforest.owo.ui.core.VerticalAlignment;
import java.util.List;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Interactive gallery of shared UI controls for Storybook and visual regression captures. */
final class UiControlsPreviewScreen extends BaseOwoScreen<FlowLayout> {
    private final @Nullable Screen parent;
    private String activeTab = "History";
    private String activeRange = "1W";
    private String activeSide = "Buy orders";
    private boolean showBuy = true;
    private boolean showSell = true;
    private boolean showVolume;

    UiControlsPreviewScreen(@Nullable Screen parent) {
        super(Component.literal("UI Controls"));
        this.parent = parent;
    }

    @Override
    protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
        return OwoUIAdapter.create(this, UIContainers::verticalFlow);
    }

    @Override
    protected void build(FlowLayout root) {
        var palette = UiStyles.palette();
        root.surface(Surface.flat(palette.screenBackdrop()));
        root.alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);

        var panel = UIContainers.verticalFlow(Sizing.fixed(480), Sizing.content());
        panel.padding(Insets.of(14));
        panel.gap(12);
        panel.surface(UiSurfaces.roundedPanel(palette.panelBackground(), 6));

        var heading = UiComponents.row(
            UiComponents.boldLabel("Shared UI Controls", palette.textPrimary()),
            UiComponents.spacer(),
            UiButton.subtle("Search", () -> {}),
            UiButton.subtle("×", this::onClose));
        panel.child(heading);

        panel.child(section("Navigation and toolbar hierarchy",
            UiComponents.row(
                UiSegmentedControl.tabs(
                    List.of(Segment.of("Order book", "Order book"), Segment.of("History", "History")),
                    this.activeTab,
                    value -> this.activeTab = value),
                UiComponents.spacer(),
                UiButton.subtle("Options", () -> {}),
                UiButton.subtleIcon(Assets.REDO_ICON, Component.literal("Refresh"), () -> {})),
            UiComponents.row(
                UiSegmentedControl.content(
                    List.of(
                        Segment.of("1H", "1H"),
                        Segment.of("1D", "1D"),
                        Segment.of("1W", "1W"),
                        Segment.of("1M", "1M")),
                    this.activeRange,
                    value -> this.activeRange = value),
                UiComponents.spacer(),
                new UiLegendToggle("Buy orders", () -> UiStyles.palette().buy(), this.showBuy,
                    value -> this.showBuy = value),
                new UiLegendToggle("Sell offers", () -> UiStyles.palette().sell(), this.showSell,
                    value -> this.showSell = value),
                new UiLegendToggle("Volume", () -> UiStyles.palette().accent(), this.showVolume,
                    value -> this.showVolume = value))));

        panel.child(section("Full-width segmented control",
            UiSegmentedControl.fill(
                List.of(
                    Segment.of("Buy orders", "Buy orders", Component.literal("Highest bids (instant sell)")),
                    Segment.of("Sell offers", "Sell offers", Component.literal("Lowest asks (instant buy)"))),
                this.activeSide,
                value -> this.activeSide = value)));

        panel.child(section("Button emphasis levels",
            UiComponents.row(
                UiButton.text("Primary", () -> {}).primary(true),
                UiButton.text("Standard", () -> {}),
                UiButton.text("Selected", () -> {}).selected(true),
                UiButton.subtle("Subtle action", () -> {}),
                UiButton.subtleIcon(Assets.REDO_ICON, Component.literal("Subtle icon"), () -> {}))));

        var field = UiComponents.textBox("Search items by name");
        panel.child(section("Themed input field", UiComponents.field(field)));

        root.child(panel);
    }

    private static FlowLayout section(String title, UIComponent... children) {
        var box = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        box.gap(6);
        box.child(UiComponents.label(title, UiStyles.palette().textMuted()));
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
