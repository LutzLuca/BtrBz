package com.github.lutzluca.btrbz.core.chat;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BazaarChatManagerTest {

    @Test
    void filledOrderShortcutIsOmittedWhenRemoteAccessIsUnavailable() {
        var original = Component.literal("[Bazaar] Your Buy Order for 64x Enchanted Diamond was filled!");

        var unchanged = BazaarChatManager.decorateFilledOrderMessage(original, false);
        Assertions.assertSame(original, unchanged);
        Assertions.assertNull(unchanged.getStyle().getClickEvent());

        var decorated = BazaarChatManager.decorateFilledOrderMessage(original, true);
        Assertions.assertTrue(decorated.getString().endsWith(" [Go To Orders]"));
        Assertions.assertNotNull(decorated.getStyle().getClickEvent());
    }
}
