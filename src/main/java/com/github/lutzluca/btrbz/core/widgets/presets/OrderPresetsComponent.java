package com.github.lutzluca.btrbz.core.widgets.presets;

import com.github.lutzluca.btrbz.BtrBz;

import com.github.lutzluca.btrbz.cache.CacheDependencies;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.widgets.cache.ClipboardTracker;
import com.github.lutzluca.btrbz.core.widgets.cache.PurseTracker;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.data.ProductIdentity;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.screen.ScreenTracker;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.ScreenTracker.ScreenInfo;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.world.inventory.ContainerInput;
import org.jetbrains.annotations.Nullable;

/** Buy-volume workflow facts and semantic preset application. */
@Slf4j
public final class OrderPresetsComponent {
    private static final int CUSTOM_AMOUNT_SLOT = 16;

    private final BazaarData bazaarData;
    private final Supplier<@Nullable IndexedProduct> openedProduct;
    private final CacheToken productChanges;
    private final ClipboardTracker clipboardTracker;
    private final PurseTracker purseTracker;
    private final ProfileConfig profileConfig;

    private final CacheToken stateChanges = CacheToken.named("order-presets.state");

    private @Nullable Integer maximumVolume;
    private int pendingVolume = -1;

    private boolean pendingPreset;
    private boolean selectingSet;
    private @Nullable String pickerProductId;
    private long cachedPresetsRevision = -1L;
    private @Nullable OrderPresetsData cachedPresets;
    @Getter
    @Accessors(fluent = true)
    private boolean inTransaction;

    public OrderPresetsComponent(
        BazaarData bazaarData,
        BazaarProductContext productContext,
        ClipboardTracker clipboardTracker,
        PurseTracker purseTracker,
        ProfileConfig profileConfig
    ) {
        this(
            bazaarData,
            Objects.requireNonNull(productContext, "productContext")::openedProduct,
            productContext.changes(),
            clipboardTracker,
            purseTracker,
            profileConfig,
            true);
    }

    OrderPresetsComponent(
        BazaarData bazaarData,
        Supplier<@Nullable IndexedProduct> openedProduct,
        CacheToken productChanges,
        ClipboardTracker clipboardTracker,
        PurseTracker purseTracker,
        ProfileConfig profileConfig,
        boolean registerScreenListeners
    ) {
        this.bazaarData = Objects.requireNonNull(bazaarData, "bazaarData");
        this.openedProduct = Objects.requireNonNull(openedProduct, "openedProduct");
        this.productChanges = Objects.requireNonNull(productChanges, "productChanges");
        this.clipboardTracker = Objects.requireNonNull(clipboardTracker, "clipboardTracker");
        this.purseTracker = Objects.requireNonNull(purseTracker, "purseTracker");
        this.profileConfig = Objects.requireNonNull(profileConfig, "profileConfig");

        this.profileConfig.normalizeAllOrderPresets(OrderPresetsData::normalizeInPlace);

        if (registerScreenListeners) {
            ScreenTracker.registerOnSwitch(current -> this.onScreenSwitch(current, ScreenTracker.get().getPrevInfo()));

            ScreenTracker.registerOnLoaded(
                info -> info.inMenu(BazaarMenuType.BuyOrderSetupVolume),
                (info, inventory) -> inventory.getItem(CUSTOM_AMOUNT_SLOT)
                    .map(GameUtils::getLore)
                    .ifPresent(this::onMaximumVolumeLoaded));
        }
    }

    public void onProfileScopeChanged() {
        this.cancelPendingPreset();
        this.selectingSet = false;
        this.pickerProductId = null;
        this.stateChanges.invalidate("profile scope changed");
    }

    public State currentState() {
        var product = this.currentProduct();
        String productId = product == null ? null : product.productId();
        var presetsData = this.effectivePresetsSnapshot();
        var activeSetId = presetsData.resolvedSetId(productId).orElse(null);
        String activeSetName = presetsData.setDisplayName(activeSetId);
        var resolvedVolumes = presetsData.resolvedVolumes(productId);
        var setOptions = new ArrayList<SetOption>();
        setOptions.add(new SetOption(
            null,
            OrderPresetsData.DEFAULT_SET_NAME,
            OrderPresetsComponent.normalizeConfiguredVolumes(presetsData.volumes())));
        for (var entry : presetsData.safeSets().entrySet()) {
            if (entry.getValue() != null) {
                setOptions.add(new SetOption(
                    entry.getKey(),
                    entry.getValue().name(),
                    entry.getValue().volumes()));
            }
        }
        boolean canAssign = productId != null && this.profileConfig.canWriteActiveScope();
        boolean pickerOpen = this.selectingSet
            && canAssign
            && setOptions.size() > 1
            && Objects.equals(this.pickerProductId, productId);
        if (!pickerOpen && this.selectingSet) {
            this.selectingSet = false;
            this.pickerProductId = null;
        }
        double price = Optional.ofNullable(product)
            .map(ProductIdentity::fromIndex)
            .flatMap(this.bazaarData::highestBuyOrderPrice)
            .map(value -> value + 0.1)
            .orElse(Double.NaN);

        return new State(
            this.maximumVolume == null ? OptionalInt.empty() : OptionalInt.of(this.maximumVolume),
            this.inTransaction,
            this.clipboardTracker.value(),
            this.purseTracker.value().orElse(Double.NaN),
            productId,
            activeSetId,
            activeSetName,
            List.copyOf(setOptions),
            canAssign,
            pickerOpen,
            this.profileConfig.scope(),
            price,
            List.copyOf(resolvedVolumes));
    }

    public boolean toggleSetPicker() {
        var product = this.currentProduct();
        String productId = product == null ? null : product.productId();
        boolean hasCustomSets = !this.profileConfig.effectiveOrderPresets().safeSets().isEmpty();
        boolean allowed = productId != null && this.profileConfig.canWriteActiveScope() && hasCustomSets;
        boolean next = allowed && !(this.selectingSet && Objects.equals(this.pickerProductId, productId));
        if (next == this.selectingSet && Objects.equals(this.pickerProductId, next ? productId : null)) {
            return false;
        }
        this.selectingSet = next;
        this.pickerProductId = next ? productId : null;
        this.stateChanges.invalidate("preset set picker toggled");
        return true;
    }

    public boolean assignProductSet(String expectedProductId, @Nullable String setId) {
        return this.assignProductSet(expectedProductId, this.profileConfig.scope(), setId);
    }

    public boolean assignProductSet(
        String expectedProductId,
        ProfileConfig.Scope expectedScope,
        @Nullable String setId
    ) {
        boolean wasSelecting = this.selectingSet;
        this.selectingSet = false;
        this.pickerProductId = null;
        if (expectedProductId == null || expectedProductId.isBlank() || expectedScope == null) {
            if (wasSelecting) {
                this.stateChanges.invalidate("preset set picker closed");
            }
            return false;
        }
        var opened = this.currentProduct();
        if (opened == null || !opened.productId().equals(expectedProductId)) {
            if (wasSelecting) {
                this.stateChanges.invalidate("preset set picker closed");
            }
            return false;
        }
        var result = this.profileConfig.mutateOrderPresetsFor(
            expectedScope,
            data -> data.assign(expectedProductId, setId));
        if (result.applied() || wasSelecting) {
            this.stateChanges.invalidate(result.applied() ? "item preset set assigned" : "preset set picker closed");
        }
        return result.applied();
    }

    public List<PresetState> currentPresets() {
        return presetsFor(this.currentState());
    }

    public CacheDependencies dataDependencies() {
        return CacheDependencies.of(
            this.stateChanges,
            this.profileConfig.presetsChanges(),
            this.clipboardTracker.changes(),
            this.purseTracker.changes(),
            this.productChanges,
            this.bazaarData.marketChanges());
    }

    public List<PresetState> presetsForState(State state) {
        return presetsFor(state);
    }

    private static List<PresetState> presetsFor(State state) {
        var price = Double.isNaN(state.pricePerUnit())
            ? Optional.<Double>empty()
            : Optional.of(state.pricePerUnit());
        OptionalInt clipboard = OptionalInt.empty();

        if (!state.clipboard().isBlank()) {
            var parsed = Utils.parseUsFormattedInt(state.clipboard());
            int cap = state.maximumVolume().orElse(GameUtils.GLOBAL_MAX_ORDER_VOLUME);
            if (parsed.isPresent() && parsed.getAsInt() > 0 && parsed.getAsInt() <= cap) {
                clipboard = parsed;
            }
        }

        return resolvePresets(
            state.volumes(),
            state.maximumVolume(),
            clipboard,
            price,
            Double.isNaN(state.purse()) ? Optional.empty() : Optional.of(state.purse()));
    }

    public static List<PresetState> resolvePresets(
        List<Integer> configuredVolumes,
        int maximumVolume,
        OptionalInt clipboardVolume,
        Optional<Double> pricePerUnit,
        Optional<Double> purse
    ) {
        return resolvePresets(configuredVolumes, OptionalInt.of(maximumVolume), clipboardVolume, pricePerUnit, purse);
    }

    public static List<PresetState> resolvePresets(
        List<Integer> configuredVolumes,
        OptionalInt maximumVolume,
        OptionalInt clipboardVolume,
        Optional<Double> pricePerUnit,
        Optional<Double> purse
    ) {
        int cap = maximumVolume.orElse(GameUtils.GLOBAL_MAX_ORDER_VOLUME);
        List<OrderPreset> presets = normalizeConfiguredVolumes(configuredVolumes).stream()
            .filter(value -> value <= cap)
            .map(value -> (OrderPreset) new OrderPreset.Fixed(value))
            .collect(Collectors.toCollection(ArrayList::new));
        presets.addFirst(new OrderPreset.Maximum());

        if (clipboardVolume.isPresent() && clipboardVolume.getAsInt() <= cap) {
            presets.add(1, new OrderPreset.Clipboard(clipboardVolume.getAsInt()));
        }

        return presets.stream().map(preset -> switch (preset) {
            case OrderPreset.Maximum _ -> resolveMaximum(
                preset, maximumVolume, pricePerUnit, purse);
            case OrderPreset.Clipboard clipboard -> resolveAmount(
                preset, clipboard.amount(), pricePerUnit, purse);
            case OrderPreset.Fixed fixed -> resolveAmount(
                preset, fixed.amount(), pricePerUnit, purse);
        }).toList();
    }

    public static List<Integer> normalizeConfiguredVolumes(List<Integer> configuredVolumes) {
        return configuredVolumes.stream()
            .filter(value -> value != null && value > 0)
            .distinct()
            .sorted()
            .toList();
    }

    public static boolean normalizeInPlace(List<Integer> volumes) {
        var normalized = normalizeConfiguredVolumes(volumes);
        if (volumes.equals(normalized)) {
            return false;
        }
        volumes.clear();
        volumes.addAll(normalized);
        return true;
    }

    public static boolean addVolume(List<Integer> volumes, int volume) {
        if (volume < 1 || volume > GameUtils.GLOBAL_MAX_ORDER_VOLUME) {
            return false;
        }
        var normalized = normalizeConfiguredVolumes(volumes);
        if (normalized.contains(volume)) {
            return false;
        }
        var updated = new ArrayList<>(normalized);
        updated.add(volume);
        updated.sort(Integer::compareTo);
        volumes.clear();
        volumes.addAll(updated);
        return true;
    }

    public static boolean removeVolume(List<Integer> volumes, int volume) {
        var updated = new ArrayList<>(volumes);
        if (!updated.removeIf(value -> value != null && value == volume)) {
            return false;
        }
        var normalized = normalizeConfiguredVolumes(updated);
        volumes.clear();
        volumes.addAll(normalized);
        return true;
    }

    public static boolean clearVolumes(List<Integer> volumes) {
        if (volumes.isEmpty()) {
            return false;
        }
        volumes.clear();
        return true;
    }

    public boolean apply(OrderPreset preset) {
        if (!BtrBz.isMarketActive()) {
            return false;
        }
        int volume = switch (preset) {
            case OrderPreset.Maximum _ -> {
                if (this.maximumVolume == null) {
                    yield 0;
                }
                var product = this.currentProduct();

                if (product == null) {
                    yield 0;
                }

                var price = this.bazaarData.highestBuyOrderPrice(ProductIdentity.fromIndex(product))
                    .map(value -> value + 0.1);

                if (price.isEmpty()) {
                    yield 0;
                }

                int cap = this.maximumVolume;
                yield GameUtils.getPurse()
                    .map(purse -> calculateMaximum(purse, price.get(), cap))
                    .orElse(0);
            }
            case OrderPreset.Clipboard clipboard -> clipboard.amount();
            case OrderPreset.Fixed fixed -> fixed.amount();
        };

        int cap = this.maximumVolume == null ? GameUtils.GLOBAL_MAX_ORDER_VOLUME : this.maximumVolume;
        if (volume <= 0 || volume > cap) {
            return false;
        }

        var client = Minecraft.getInstance();
        var current = ScreenTracker.get().getCurrInfo();
        var container = current.getGenericContainerScreen();

        if (!(current.getScreen() instanceof SignEditScreen) && container.isEmpty()) {
            return false;
        }

        if (client.player == null || client.gameMode == null) {
            return false;
        }

        this.pendingPreset = true;
        this.pendingVolume = volume;

        if (current.getScreen() instanceof SignEditScreen sign) {
            GameUtils.submitSignValue(sign, String.valueOf(volume));
            this.pendingPreset = false;
            this.pendingVolume = -1;
            return true;
        }

        client.gameMode.handleContainerInput(
            container.get().getMenu().containerId,
            CUSTOM_AMOUNT_SLOT,
            1,
            ContainerInput.PICKUP,
            client.player);
        return true;
    }

    void onScreenSwitch(ScreenInfo current, ScreenInfo previous) {
        if (current.inMenu(BazaarMenuType.BuyOrderSetupVolume)
            && previous.inMenu(BazaarMenuType.Item)) {
            var parsed = current.getItemStack(CUSTOM_AMOUNT_SLOT)
                .map(GameUtils::getLore)
                .map(OrderPresetsComponent::readMaximumVolume)
                .orElse(OptionalInt.empty());
            this.maximumVolume = parsed.isPresent() ? parsed.getAsInt() : null;
            this.inTransaction = true;
            this.stateChanges.invalidate("order preset transaction started");
            return;
        }

        if (BtrBz.isMarketActive() && previous.inMenu(BazaarMenuType.BuyOrderSetupVolume)
            && current.getScreen() instanceof SignEditScreen sign
            && this.pendingPreset
            && this.pendingVolume > 0) {
            int cap = this.maximumVolume == null ? GameUtils.GLOBAL_MAX_ORDER_VOLUME : this.maximumVolume;
            if (this.pendingVolume <= cap) {
                GameUtils.submitSignValue(sign, String.valueOf(this.pendingVolume));
            }
            this.pendingPreset = false;
            this.pendingVolume = -1;
            return;
        }

        if (this.inTransaction && previous.getScreen() instanceof SignEditScreen
            && current.getScreen() == null) {
            return;
        }

        boolean orderFlow = current.inMenu(
            BazaarMenuType.BuyOrderSetupVolume,
            BazaarMenuType.BuyOrderSetupPrice,
            BazaarMenuType.BuyOrderConfirmation)
            || (current.getScreen() instanceof SignEditScreen && previous.inMenu(
                BazaarMenuType.BuyOrderSetupVolume,
                BazaarMenuType.BuyOrderSetupPrice));

        if (this.inTransaction && !orderFlow) {
            this.cancelTransaction();
        }
    }

    public void cancelTransaction() {
        this.cancelPendingPreset();
        this.inTransaction = false;
        this.selectingSet = false;
        this.pickerProductId = null;
        this.maximumVolume = null;
        this.stateChanges.invalidate("order preset transaction ended");
    }

    public void cancelPendingPreset() {
        this.pendingPreset = false;
        this.pendingVolume = -1;
    }

    void onMaximumVolumeLoaded(List<String> lore) {
        var parsed = readMaximumVolume(lore);
        if (parsed.isPresent()) {
            this.setMaximumVolume(parsed.getAsInt(), "maximum order volume loaded");
        }
    }

    private OrderPresetsData effectivePresetsSnapshot() {
        long revision = this.profileConfig.presetsChanges().revision();
        if (this.cachedPresets == null || this.cachedPresetsRevision != revision) {
            this.cachedPresets = this.profileConfig.effectiveOrderPresets();
            this.cachedPresetsRevision = revision;
        }
        return this.cachedPresets;
    }

    private @Nullable IndexedProduct currentProduct() {
        return this.openedProduct.get();
    }

    private void setMaximumVolume(int value, String reason) {
        if (this.maximumVolume != null && this.maximumVolume == value) {
            return;
        }

        this.maximumVolume = value;
        this.stateChanges.invalidate(reason);
    }

    static OptionalInt readMaximumVolume(List<String> lore) {
        if (lore == null) {
            return OptionalInt.empty();
        }
        for (String rawLine : lore) {
            if (rawLine == null) {
                continue;
            }
            String cleaned = Utils.cleanDisplayName(rawLine);
            if (!cleaned.startsWith("Buy up to ")) {
                continue;
            }
            String value = cleaned.substring("Buy up to ".length()).trim();
            if (value.endsWith(".")) {
                value = value.substring(0, value.length() - 1).trim();
            }
            if (value.endsWith("x") || value.endsWith("X")) {
                value = value.substring(0, value.length() - 1).trim();
            }
            var parsed = Utils.parseUsFormattedInt(value);
            if (parsed.isPresent()) {
                int amount = parsed.getAsInt();
                if (amount >= 1 && amount <= GameUtils.GLOBAL_MAX_ORDER_VOLUME) {
                    return OptionalInt.of(amount);
                }
            }
        }
        return OptionalInt.empty();
    }

    private static PresetState resolveAmount(
        OrderPreset preset,
        int amount,
        Optional<Double> price,
        Optional<Double> purse
    ) {
        if (price.isEmpty()) {
            return new PresetState.Available(preset, amount);
        }

        if (purse.isEmpty()) {
            return new PresetState.PurseUnavailable(preset);
        }

        if (amount * price.get() > purse.get()) {
            return new PresetState.InsufficientCoins(preset);
        }

        return new PresetState.Available(preset, amount);
    }

    private static PresetState resolveMaximum(
        OrderPreset preset,
        OptionalInt maximumVolume,
        Optional<Double> price,
        Optional<Double> purse
    ) {
        if (maximumVolume.isEmpty()) {
            return new PresetState.MaximumUnavailable(preset);
        }

        if (price.isEmpty()) {
            return new PresetState.PriceUnavailable(preset);
        }

        if (purse.isEmpty()) {
            return new PresetState.PurseUnavailable(preset);
        }

        int volume = calculateMaximum(purse.get(), price.get(), maximumVolume.getAsInt());

        if (volume <= 0) {
            return new PresetState.CannotAffordSingleItem(preset, price.get() - purse.get());
        }

        return new PresetState.Available(preset, volume);
    }

    static int calculateMaximum(double purse, double price, int maximumVolume) {
        return Math.min((int) (purse / price), maximumVolume);
    }

    public sealed interface PresetState permits PresetState.Available, PresetState.Unavailable {
        OrderPreset preset();

        record Available(OrderPreset preset, int resolvedVolume) implements PresetState {}

        sealed interface Unavailable extends PresetState permits MaximumUnavailable, PriceUnavailable,
            PurseUnavailable, InsufficientCoins, CannotAffordSingleItem {}

        record MaximumUnavailable(OrderPreset preset) implements Unavailable {}

        record PriceUnavailable(OrderPreset preset) implements Unavailable {}

        record PurseUnavailable(OrderPreset preset) implements Unavailable {}

        record InsufficientCoins(OrderPreset preset) implements Unavailable {}

        record CannotAffordSingleItem(OrderPreset preset, double missingCoins) implements Unavailable {}
    }

    public record SetOption(@Nullable String setId, String name, List<Integer> volumes) {
        public SetOption {
            Objects.requireNonNull(name, "name");
            volumes = volumes == null ? List.of() : List.copyOf(volumes);
        }
    }

    public record State(
        OptionalInt maximumVolume,
        boolean inTransaction,
        String clipboard,
        double purse,
        @Nullable String productId,
        @Nullable String activeSetId,
        String activeSetName,
        List<SetOption> availableSets,
        boolean canAssign,
        boolean selectingSet,
        ProfileConfig.Scope scope,
        double pricePerUnit,
        List<Integer> volumes
    ) {}

}
