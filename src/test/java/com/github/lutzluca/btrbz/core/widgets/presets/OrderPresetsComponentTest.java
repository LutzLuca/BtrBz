package com.github.lutzluca.btrbz.core.widgets.presets;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.lutzluca.btrbz.cache.CacheRevisions;
import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.Config;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.core.widgets.presets.OrderPresetsComponent.PresetState;
import com.github.lutzluca.btrbz.core.widgets.cache.ClipboardTracker;
import com.github.lutzluca.btrbz.core.widgets.cache.PurseTracker;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import com.github.lutzluca.btrbz.screen.BazaarProductContext;
import com.github.lutzluca.btrbz.screen.ScreenTracker.BazaarMenuType;
import com.github.lutzluca.btrbz.screen.ScreenTracker.ScreenInfo;
import com.github.lutzluca.btrbz.utils.GameUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class OrderPresetsComponentTest {
    @Test
    void pendingCancellationRetainsQuantityWorkflowButTransactionResetClearsIt() {
        var data = new BazaarData();
        var clipboard = new ClipboardTracker(() -> "");
        clipboard.initialize();
        var profileConfig = new ProfileConfig(Config::new, () -> {});
        var presets = new OrderPresetsComponent(data, new BazaarProductContext(data), clipboard,
            new PurseTracker(Optional::empty), profileConfig);
        presets.onScreenSwitch(menu(BazaarMenuType.BuyOrderSetupVolume), menu(BazaarMenuType.Item));
        Assertions.assertTrue(presets.currentState().maximumVolume().isEmpty());
        presets.onMaximumVolumeLoaded(List.of("Buy up to 128x."));

        presets.cancelPendingPreset();

        Assertions.assertTrue(presets.inTransaction());
        Assertions.assertEquals(OptionalInt.of(128), presets.currentState().maximumVolume());

        // Profile verification/scope updates preserve the active menu's quantity limit while clearing pending clicks.
        presets.onProfileScopeChanged();

        Assertions.assertTrue(presets.inTransaction());
        Assertions.assertEquals(OptionalInt.of(128), presets.currentState().maximumVolume());

        presets.cancelTransaction();

        Assertions.assertFalse(presets.inTransaction());
        Assertions.assertTrue(presets.currentState().maximumVolume().isEmpty());
    }

    @Test
    void parsesHypixelMaximumVolumeLoreWithOrWithoutTrailingPeriodAndDisablesMaxUntilLoaded() {
        Assertions.assertEquals(OptionalInt.of(256), OrderPresetsComponent.readMaximumVolume(
            List.of("Buy Order Quantity", "Buy up to 256x.", "Click to specify!")));
        Assertions.assertEquals(OptionalInt.of(128), OrderPresetsComponent.readMaximumVolume(
            List.of("Buy up to 128x")));
        Assertions.assertEquals(OptionalInt.of(71_680), OrderPresetsComponent.readMaximumVolume(
            List.of("§7Buy up to §a71,680x.")));
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Buy up to 0x.")).isEmpty());
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Buy up to 99,999x.")).isEmpty());
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Buy up to many.")).isEmpty());
        Assertions.assertTrue(OrderPresetsComponent.readMaximumVolume(List.of("Click to specify!")).isEmpty());

        var unread = OrderPresetsComponent.resolvePresets(
            List.of(64, 1024), OptionalInt.empty(), OptionalInt.empty(), Optional.of(10.0), Optional.of(50_000.0));
        Assertions.assertInstanceOf(PresetState.MaximumUnavailable.class, unread.getFirst());

        var capped = OrderPresetsComponent.resolvePresets(
            List.of(64, 1024), OptionalInt.of(256), OptionalInt.of(500), Optional.of(10.0), Optional.of(50_000.0));
        Assertions.assertEquals(List.of(
            new PresetState.Available(new OrderPreset.Maximum(), 256),
            new PresetState.Available(new OrderPreset.Fixed(64), 64)), capped);
    }

    @Test
    void normalizesDurableConfiguredVolumesAscending() {
        assertEquals(
            List.of(2, 10),
            OrderPresetsComponent.normalizeConfiguredVolumes(Arrays.asList(10, null, -1, 2, 10)));
    }

    @Test
    void volumeMutationHelpersNormalizeDeduplicateAndRejectInvalidValues() {
        var volumes = new ArrayList<>(Arrays.asList(128, 64, 64, -5));

        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, 64));
        Assertions.assertTrue(OrderPresetsComponent.addVolume(volumes, 32));
        Assertions.assertEquals(List.of(32, 64, 128), volumes);
        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, 64));
        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, 0));
        Assertions.assertFalse(OrderPresetsComponent.addVolume(volumes, GameUtils.GLOBAL_MAX_ORDER_VOLUME + 1));

        Assertions.assertTrue(OrderPresetsComponent.removeVolume(volumes, 64));
        Assertions.assertEquals(List.of(32, 128), volumes);
        Assertions.assertFalse(OrderPresetsComponent.removeVolume(volumes, 999));

        Assertions.assertTrue(OrderPresetsComponent.clearVolumes(volumes));
        Assertions.assertTrue(volumes.isEmpty());
        Assertions.assertFalse(OrderPresetsComponent.clearVolumes(volumes));
    }

    @Test
    void rendersMaximumClipboardThenAscendingConfiguredVolumes() {
        var states = OrderPresetsComponent.resolvePresets(
            List.of(10, 2, 2_000), 1_000, OptionalInt.of(3),
            Optional.of(10.0), Optional.of(55.0));
        assertEquals(List.of(
            new PresetState.Available(new OrderPreset.Maximum(), 5),
            new PresetState.Available(new OrderPreset.Clipboard(3), 3),
            new PresetState.Available(new OrderPreset.Fixed(2), 2),
            new PresetState.InsufficientCoins(new OrderPreset.Fixed(10))), states);
    }

    @Test
    void keepsCapturedFixedValuesAvailableWithoutMarketPrice() {
        assertEquals(List.of(
            new PresetState.PriceUnavailable(new OrderPreset.Maximum()),
            new PresetState.Available(new OrderPreset.Fixed(2), 2)),
            OrderPresetsComponent.resolvePresets(
                List.of(2), 1_000, OptionalInt.empty(), Optional.empty(), Optional.empty()));
    }

    @Test
    void distinguishesMissingPurseAndInsufficientCoins() {
        assertEquals(List.of(
            new PresetState.PurseUnavailable(new OrderPreset.Maximum()),
            new PresetState.PurseUnavailable(new OrderPreset.Fixed(2))),
            OrderPresetsComponent.resolvePresets(
                List.of(2), 1_000, OptionalInt.empty(), Optional.of(10.0), Optional.empty()));
        assertEquals(List.of(
            new PresetState.CannotAffordSingleItem(new OrderPreset.Maximum(), 5.0),
            new PresetState.InsufficientCoins(new OrderPreset.Fixed(2))),
            OrderPresetsComponent.resolvePresets(
                List.of(2), 1_000, OptionalInt.empty(), Optional.of(10.0), Optional.of(5.0)));
    }

    @Test
    void rejectsStaleItemAssignmentWhenOpenedProductDoesNotMatch() {
        var data = new BazaarData();
        var openedProduct = new IndexedProduct[1];
        var clipboard = new ClipboardTracker(() -> "");
        clipboard.initialize();
        var config = new Config();
        var profileConfig = new ProfileConfig(() -> config, () -> {});
        var bulkId = new String[1];
        profileConfig.mutateOrderPresets(presetsData -> {
            bulkId[0] = presetsData.createSet("Bulk", List.of(1024, 10240)).orElseThrow();
            return true;
        });
        var presets = new OrderPresetsComponent(
            data,
            () -> openedProduct[0],
            CacheToken.named("test.product"),
            clipboard,
            new PurseTracker(Optional::empty),
            profileConfig,
            false);

        var initialScope = profileConfig.scope();

        // No opened product -> rejects assignment.
        Assertions.assertFalse(presets.assignProductSet("ENCHANTED_DIAMOND", initialScope, bulkId[0]));
        Assertions.assertEquals(0, profileConfig.effectiveOrderPresets().totalAssignedItems());

        // Opened product mismatch -> rejects stale assignment.
        openedProduct[0] = new IndexedProduct("BOOSTER_COOKIE", "Booster Cookie");
        Assertions.assertFalse(presets.assignProductSet("ENCHANTED_DIAMOND", initialScope, bulkId[0]));
        Assertions.assertEquals(0, profileConfig.effectiveOrderPresets().totalAssignedItems());

        // Stale profile scope -> rejects assignment even when product matches.
        var otherScope = new ProfileConfig.Scope.Verified(UUID.fromString("57ae3cb0-fa01-4eb2-bc51-34529412d3bb"));
        Assertions.assertFalse(presets.assignProductSet("BOOSTER_COOKIE", otherScope, bulkId[0]));
        Assertions.assertEquals(0, profileConfig.effectiveOrderPresets().totalAssignedItems());

        // Matching opened product and scope -> applies and reflects in currentState while keeping MAX global.
        Assertions.assertTrue(presets.assignProductSet("BOOSTER_COOKIE", initialScope, bulkId[0]));
        var state = presets.currentState();
        Assertions.assertEquals(bulkId[0], state.activeSetId());
        Assertions.assertEquals("Bulk", state.activeSetName());
        Assertions.assertEquals(List.of(1024, 10240), state.volumes());
        Assertions.assertEquals(List.of(1024, 10240), state.availableSets().get(1).volumes());
        Assertions.assertInstanceOf(OrderPreset.Maximum.class, presets.currentPresets().getFirst().preset());

        // Toggling set picker invalidates dependencies; selecting the already-active set closes picker and invalidates.
        var revBeforeToggle = CacheRevisions.capture(presets.dataDependencies());
        Assertions.assertTrue(presets.toggleSetPicker());
        Assertions.assertTrue(presets.currentState().selectingSet());
        var revWhileOpen = CacheRevisions.capture(presets.dataDependencies());
        Assertions.assertNotEquals(revBeforeToggle, revWhileOpen);

        Assertions.assertFalse(presets.assignProductSet("BOOSTER_COOKIE", initialScope, bulkId[0]));
        Assertions.assertFalse(presets.currentState().selectingSet());
        Assertions.assertNotEquals(revWhileOpen, CacheRevisions.capture(presets.dataDependencies()));
    }

    private static ScreenInfo menu(BazaarMenuType menu) {
        return new ScreenInfo(null) {
            @Override
            public boolean inMenu(BazaarMenuType candidate) {
                return candidate == menu;
            }
        };
    }
}
