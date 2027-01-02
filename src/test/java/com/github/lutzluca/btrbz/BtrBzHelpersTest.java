package com.github.lutzluca.btrbz;

import com.github.lutzluca.btrbz.core.runtime.Activation;
import com.github.lutzluca.btrbz.core.runtime.FeatureRuntime;
import com.github.lutzluca.btrbz.data.BazaarData;
import com.github.lutzluca.btrbz.data.ConversionEvent;
import com.github.lutzluca.btrbz.utils.MessageQueue.Level;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BtrBz clipboard context and conversion refresh wording")
final class BtrBzHelpersTest {

    @Test
    void narrowsClipboardPollingToPresetContexts() {
        Assertions.assertFalse(BtrBz.isClipboardPresetContext(false, true, false, true, true));
        Assertions.assertTrue(BtrBz.isClipboardPresetContext(true, true, false, false, false));
        Assertions.assertFalse(BtrBz.isClipboardPresetContext(true, false, false, false, false));
        Assertions.assertFalse(BtrBz.isClipboardPresetContext(true, false, false, true, true));

        // Sign screens only poll when part of a preset transaction or coming from BuyOrderSetupVolume.
        Assertions.assertFalse(BtrBz.isClipboardPresetContext(true, false, true, false, false));
        Assertions.assertTrue(BtrBz.isClipboardPresetContext(true, false, true, true, false));
        Assertions.assertTrue(BtrBz.isClipboardPresetContext(true, false, true, false, true));
        Assertions.assertTrue(BtrBz.isClipboardPresetContext(true, false, true, true, true));

        // Market hibernation keeps activation active while suspending runtime features and clipboard polling.
        var activation = new Activation(() -> true, () -> true, _ -> {});
        activation.refresh();
        var runtime = new FeatureRuntime(
            activation, new BazaarData(), () -> {}, () -> {}, () -> {}, () -> {});
        runtime.activate();
        Assertions.assertTrue(BtrBz.isClipboardPresetContext(runtime.isMarketActive(), true, false, false, false));

        runtime.hibernate();
        Assertions.assertTrue(activation.isActive());
        Assertions.assertFalse(runtime.isMarketActive());
        Assertions.assertFalse(BtrBz.isClipboardPresetContext(runtime.isMarketActive(), true, false, false, false));
        Assertions.assertFalse(BtrBz.isClipboardPresetContext(runtime.isMarketActive(), false, true, true, true));
    }

    @Test
    void formatsManualConversionRefreshWordingByChangeAndCompleteness() {
        var unchanged = BtrBz.manualRefreshSuccessNotice(
            new ConversionEvent(ConversionEvent.Kind.RefreshSuccess, true, false, ""));
        Assertions.assertTrue(unchanged.isPresent());
        Assertions.assertEquals("Bazaar conversion index is already up to date", unchanged.get().message());
        Assertions.assertEquals(Level.Info, unchanged.get().level());

        var changed = BtrBz.manualRefreshSuccessNotice(
            new ConversionEvent(ConversionEvent.Kind.RefreshSuccess, true, true, ""));
        Assertions.assertTrue(changed.isPresent());
        Assertions.assertEquals("Updated Bazaar conversion index", changed.get().message());
        Assertions.assertEquals(Level.Info, changed.get().level());

        var partial = BtrBz.manualRefreshSuccessNotice(
            new ConversionEvent(
                ConversionEvent.Kind.RefreshSuccess,
                true,
                true,
                "Applied partial index with 2 missing products"));
        Assertions.assertTrue(partial.isPresent());
        Assertions.assertEquals("Applied partial index with 2 missing products", partial.get().message());
        Assertions.assertEquals(Level.Warn, partial.get().level());

        var automatic = BtrBz.manualRefreshSuccessNotice(
            new ConversionEvent(ConversionEvent.Kind.RefreshSuccess, false, false, ""));
        Assertions.assertTrue(automatic.isEmpty());
    }
}
