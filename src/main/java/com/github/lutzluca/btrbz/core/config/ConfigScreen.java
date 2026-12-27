package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.ProfileMode;
import com.github.lutzluca.btrbz.core.runtime.ProfileTracker;
import com.github.lutzluca.btrbz.core.orderdisplay.OrderTooltipProvider;
import com.github.lutzluca.btrbz.core.productinfo.ProductInfoConfig;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.widgets.WidgetDefinition;
import com.github.lutzluca.btrbz.core.widgets.WidgetId;
import com.github.lutzluca.btrbz.core.widgets.WidgetRegistry;
import com.github.lutzluca.btrbz.core.widgets.WidgetRuntime;
import com.github.lutzluca.btrbz.core.widgets.config.WidgetStateStore;
import com.github.lutzluca.btrbz.utils.GameUtils;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class ConfigScreen {

    private final WidgetRuntime widgetRuntime;
    private final Runnable orderBookHintsChanged;
    private final Activation activation;
    private final ProfileConfig profileConfig;
    private final ProfileTracker profileTracker;
    private final OrderTooltipProvider tooltipProvider;
    private final Function<Screen, Screen> alertScreenFactory;
    private final Function<Screen, Screen> presetSetsScreenFactory;

    public ConfigScreen(
        WidgetRuntime widgetRuntime,
        Activation activation,
        ProfileConfig profileConfig,
        ProfileTracker profileTracker,
        OrderTooltipProvider tooltipProvider,
        Runnable orderBookHintsChanged,
        Function<Screen, Screen> alertScreenFactory,
        Function<Screen, Screen> presetSetsScreenFactory
    ) {
        this.widgetRuntime = Objects.requireNonNull(widgetRuntime, "widgetRuntime cannot be null");
        this.orderBookHintsChanged = Objects.requireNonNull(orderBookHintsChanged, "orderBookHintsChanged");
        this.activation = Objects.requireNonNull(activation, "activation cannot be null");
        this.profileConfig = Objects.requireNonNull(profileConfig, "profileConfig cannot be null");
        this.profileTracker = Objects.requireNonNull(profileTracker, "profileTracker cannot be null");
        this.tooltipProvider = Objects.requireNonNull(tooltipProvider, "tooltipProvider cannot be null");
        this.alertScreenFactory = Objects.requireNonNull(alertScreenFactory, "alertScreenFactory cannot be null");
        this.presetSetsScreenFactory = Objects.requireNonNull(
            presetSetsScreenFactory, "presetSetsScreenFactory cannot be null");
    }

    public void open() {
        var client = Minecraft.getInstance();
        client.schedule(() -> GameUtils.setScreen(this.create(GameUtils.screen())));
    }

    public Screen create(Screen parent) {
        return YetAnotherConfigLib.create(
            ConfigStore.get().handler(), (_, config, builder) -> {
                var title = Component.literal(BtrBz.MOD_ID).withStyle(UiStyles.modLabel());
                builder.title(title)
                    .save(ConfigStore.get()::save)
                    .screenInit(_ -> title.setStyle(UiStyles.modLabel()));
                this.buildCategories(builder, config);

                return builder;
            }).generateScreen(parent);
    }

    private void buildCategories(YetAnotherConfigLib.Builder builder, Config config) {
        var productInfoGroup = config.productInfo.createGroupWithPresetOptions();

        var general = ConfigCategory
            .createBuilder()
            .name(Component.literal("General"))
            .tooltip(Component.literal("Configure BtrBz activation, profile mode, and setup presets."))
            .group(this.activationGroup(config))
            .group(this.profileGroup())
            .group(this.presetsGroup(productInfoGroup))
            .build();

        var widgetBuilder = ConfigCategory.createBuilder()
            .name(Component.literal("Widgets"))
            .tooltip(Component.literal("Configure BtrBz widgets and the Widget Manager."))
            .options(this.widgetManagerOptions())
            .options(widgetOptions(
                this.widgetRuntime.registry(),
                (screen, id) -> GameUtils.setScreen(
                    this.widgetRuntime.createManagementScreenForWidget(screen, id))));
        var widgets = widgetBuilder.build();

        var ordersAndNotifications = ConfigCategory
            .createBuilder()
            .name(Component.literal("Orders & Notifications"))
            .tooltip(Component.literal(
                "Configure order-status notifications, highlighting, and alerts."))
            .groups(config.trackedOrders.createGroups(this.tooltipProvider::onQueueDisplayModeChanged))
            .group(config.orderHighlight.createGroup())
            .group(config.alert.createGroup(screen -> GameUtils.setScreen(this.alertScreenFactory.apply(screen))))
            .build();

        var interfaceAndTooltips = ConfigCategory
            .createBuilder()
            .name(Component.literal("Interface & Tooltips"))
            .tooltip(Component.literal(
                "Configure hover tooltips, product information, price helpers, and Bazaar chat cleanup."))
            .group(config.claimableOrderIndicator.createGroup())
            .group(config.orderListTooltip.createGroup(
                () -> this.tooltipProvider.onListSettingsChanged("order-list tooltip setting changed")))
            .group(config.orderItemTooltip.createGroup(this.tooltipProvider::onItemSettingsChanged))
            .group(config.orderBookHints.createGroup(this.orderBookHintsChanged))
            .group(config.itemInfo.createGroup())
            .group(productInfoGroup.group())
            .group(config.chatFilter.createGroup())
            .build();

        var orderWorkflow = ConfigCategory
            .createBuilder()
            .name(Component.literal("Order Workflow"))
            .tooltip(Component.literal(
                "Shortcuts for placing, cancelling and flipping orders, plus checks to catch pricing mistakes."))
            .groups(config.orderActions.createGroups())
            .group(config.flipHelper.createGroup())
            .group(config.orderProtection.createGroup())
            .build();

        builder
            .category(general)
            .category(widgets)
            .category(ordersAndNotifications)
            .category(interfaceAndTooltips)
            .category(orderWorkflow);
    }

    private OptionGroup activationGroup(Config config) {
        var enabled = Option
            .<Boolean>createBuilder()
            .name(Component.literal("Enable BtrBz"))
            .description(ConfigUi.createDescription("Allow BtrBz to run. Each feature keeps its own on/off setting."))
            .binding(
                true,
                () -> config.enabled,
                value -> {
                    config.enabled = value;
                    this.activation.refresh();
                })
            .controller(ConfigUi::createBooleanController);
        var alwaysActive = Option
            .<Boolean>createBuilder()
            .name(Component.literal("Always Active"))
            .description(ConfigUi.createDescription(
                "Run BtrBz outside SkyBlock too, without waiting for Hypixel to confirm your location."))
            .binding(
                false,
                () -> config.alwaysActive,
                value -> {
                    config.alwaysActive = value;
                    this.activation.refresh();
                })
            .controller(ConfigUi::createBooleanController);

        return OptionGroup
            .createBuilder()
            .name(Component.literal("Activation"))
            .description(ConfigUi.createDescription(
                "Choose whether BtrBz runs only in SkyBlock or everywhere."))
            .options(new OptionGrouping(enabled).addOptions(alwaysActive).build())
            .build();
    }

    private OptionGroup profileGroup() {
        var capturedScope = this.profileConfig.scope();
        boolean writable = this.profileConfig.canWriteActiveScope();

        var profileMode = Option.<ProfileMode.Preference>createBuilder()
            .name(Component.literal("Profile Mode"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Choose whether BtrBz auto-detects Normal and Ironman profiles or uses a manual selection."),
                ConfigUi.text(
                    "Ironman hides inaccessible Bazaar features while keeping Booster Cookies and NPC sell "
                        + "prices active."),
                ConfigUi.note("Active scope: " + this.profileConfig.scopeDescription()
                    + ". You can also switch with /btrbz profile mode <auto|normal|ironman>."))))
            .available(writable)
            .binding(
                ProfileMode.Preference.Auto,
                this.profileConfig::effectiveProfileMode,
                value -> {
                    if (this.profileConfig.setProfileModeFor(capturedScope, value).applied()) {
                        this.profileTracker.refreshModePreference();
                    }
                })
            .controller(option -> EnumControllerBuilder.create(option)
                .enumClass(ProfileMode.Preference.class)
                .formatValue(pref -> Component.literal(pref.label())))
            .build();

        var taxRate = Option.<TaxRateTier>createBuilder()
            .name(Component.literal("Bazaar Tax"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Bazaar sell tax rate used for profit calculations and daily limit estimates, "
                        + "matching your Bazaar Flipper level in the Community Shop."),
                ConfigUi.note("Active scope: " + this.profileConfig.scopeDescription()
                    + ". You can also use /btrbz tax set <1.0|1.125|1.25>."))))
            .available(writable)
            .binding(
                TaxRateTier.Flipper1,
                () -> TaxRateTier.fromRate(this.profileConfig.effectiveTax()),
                value -> this.profileConfig.setTaxFor(capturedScope, value.rate()))
            .controller(option -> EnumControllerBuilder.create(option)
                .enumClass(TaxRateTier.class)
                .formatValue(tier -> Component.literal(tier.label())))
            .build();

        var manageProfiles = ButtonOption.createBuilder()
            .name(Component.literal("Manage SkyBlock Profiles"))
            .text(Component.literal("Open"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Compare this profile against shared defaults, reset custom settings, or copy settings "
                        + "from another SkyBlock profile."),
                ConfigUi.note(
                    this.profileTracker.status().description() + " You can also run /btrbz profile."))))
            .action((screen, _) -> GameUtils.setScreen(new ProfileManagementScreen(
                screen,
                this.profileConfig,
                this.profileTracker,
                profileMode.changed(),
                taxRate.changed(),
                mutatedDomain -> {
                    if (mutatedDomain == null || mutatedDomain == ProfileConfig.Domain.ProfileMode) {
                        this.profileTracker.refreshModePreference();
                        profileMode.forgetPendingValue();
                    }
                    if (mutatedDomain == null || mutatedDomain == ProfileConfig.Domain.Tax) {
                        taxRate.forgetPendingValue();
                    }
                })))
            .build();

        return OptionGroup
            .createBuilder()
            .name(Component.literal("SkyBlock Profiles"))
            .description(ConfigUi.createDescription(
                "Bookmarks, presets, tax, daily limit, and profile mode are saved per SkyBlock profile."))
            .options(List.of(profileMode, taxRate, manageProfiles))
            .build();
    }

    enum TaxRateTier {
        Standard(1.25, "1.25% (Base)"),
        Flipper1(1.125, "1.125% (Flipper I)"),
        Flipper2(1.0, "1.0% (Flipper II)");

        private final double rate;
        private final String label;

        TaxRateTier(double rate, String label) {
            this.rate = rate;
            this.label = label;
        }

        double rate() {
            return this.rate;
        }

        String label() {
            return this.label;
        }

        static TaxRateTier fromRate(double value) {
            if (Math.abs(value - 1.0) <= 0.01) {
                return Flipper2;
            }
            if (Math.abs(value - 1.25) <= 0.01) {
                return Standard;
            }
            return Flipper1;
        }
    }

    private OptionGroup presetsGroup(ProductInfoConfig.GroupWithPresetOptions productInfoOptions) {
        var fullPreset = ButtonOption.createBuilder()
            .name(Component.literal("Full BtrBz Tooltips (Recommended)"))
            .text(Component.literal("Apply"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text("""
                    Use BtrBz's unified item tooltip lines in one consistent format. Enables:
                    - Product Information
                    - Bazaar Buy & Sell Price tooltips
                    - NPC Sell Price tooltips
                    - Essence Cost estimates"""),
                ConfigUi.note(
                    "May interfere with other mods and produce duplicate price lines in tooltips. "
                        + "Click Save Changes to persist."))))
            .action((_, _) -> ConfigPresets.applyFullPresetPending(productInfoOptions))
            .build();

        var companionPreset = ButtonOption.createBuilder()
            .name(Component.literal("Companion Mode (Hide BtrBz Price Tooltips)"))
            .text(Component.literal("Apply"))
            .description(ConfigUi.createDescription(() -> ConfigUi.paragraphs(
                ConfigUi.text(
                    "Optional preset if you prefer keeping item tooltip prices from another mod. "
                        + "Turns off BtrBz's Bazaar price, NPC sell price, and essence cost tooltip lines."),
                ConfigUi.text(
                    "Item Info (I), order tracking, alerts, order protection, and widgets stay untouched."),
                ConfigUi.note("Updates pending Product Information toggles. Click Save Changes to persist."))))
            .action((_, _) -> ConfigPresets.applyCompanionPresetPending(productInfoOptions))
            .build();

        return OptionGroup
            .createBuilder()
            .name(Component.literal("Setup Presets"))
            .description(ConfigUi.createDescription(
                "Switch between BtrBz's unified tooltips or hiding BtrBz price lines alongside other mods."))
            .options(List.of(fullPreset, companionPreset))
            .build();
    }

    static List<ButtonOption> widgetOptions(
        WidgetRegistry registry,
        BiConsumer<Screen, WidgetId> openWidgetManager
    ) {
        return registry.all().stream()
            .map(definition -> widgetOption(definition, openWidgetManager))
            .toList();
    }

    private List<Option<?>> widgetManagerOptions() {
        var openManager = ButtonOption.createBuilder()
            .name(Component.literal("Open Widget Manager"))
            .text(Component.literal("Open"))
            .description(ConfigUi.createDescription(
                "Open the widget manager without using the Bazaar quick-access button.",
                ConfigImages.WidgetManagerButton))
            .action((screen, _) -> GameUtils.setScreen(
                this.widgetRuntime.createManagementScreen(screen)))
            .build();

        var managePresetGroups = ButtonOption.createBuilder()
            .name(Component.literal("Quantity Presets"))
            .text(Component.literal("Manage"))
            .description(ConfigUi.createDescription(
                "Edit default quantities, create named preset groups, and search items by name to assign them."))
            .action((screen, _) -> GameUtils.setScreen(this.presetSetsScreenFactory.apply(screen)))
            .build();

        var resetPosition = ButtonOption.createBuilder()
            .name(Component.literal("Reset Widget Manager Button Position"))
            .text(Component.literal("Reset"))
            .description(ConfigUi.createDescription(
                "Restore the Bazaar quick-access button to its default position."))
            .action((_, _) -> this.widgetRuntime.stateStore().commit(WidgetStateStore::resetManagerLauncherPosition))
            .build();

        return List.of(openManager, managePresetGroups, resetPosition);
    }

    private static ButtonOption widgetOption(
        WidgetDefinition<?, ?, ?> definition,
        BiConsumer<Screen, WidgetId> openWidgetManager
    ) {
        String name = definition.getDisplayName();
        WidgetId id = definition.getId();

        String responsibility = definition.getDescription().isBlank()
            ? "Open the Widget Manager focused on " + name + "."
            : definition.getDescription();
        Component description = ConfigUi.paragraphs(
            Component.literal(responsibility),
            Component.literal("Move, resize and edit this widget in the Widget Manager."));
        var image = ConfigImages.forWidget(id);

        var optionDescription = image == null
            ? ConfigUi.createDescription(description)
            : ConfigUi.createDescription(description, image);

        return ButtonOption.createBuilder()
            .name(Component.literal(name))
            .text(Component.literal("Configure"))
            .description(optionDescription)
            .action((screen, _) -> openWidgetManager.accept(screen, id))
            .build();
    }
}
