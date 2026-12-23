package com.github.lutzluca.btrbz.data.conversions;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("LegacyNbtParser")
final class LegacyNbtParserTest {

    @Test
    void parsesIndexedListsAndNestedCompounds() throws CommandSyntaxException {
        var tag = LegacyNbtParser.parse(
            "{display:{Name:\"§aTest\",Lore:[0:\"Line 1\",1:\"Line 2\"]},ExtraAttributes:{id:\"TEST\"}}");

        var display = tag.getCompound("display").orElseThrow();
        Assertions.assertEquals("§aTest", display.getString("Name").orElseThrow());
        var lore = display.getList("Lore").orElseThrow();
        Assertions.assertEquals(2, lore.size());
        Assertions.assertEquals("Line 1", lore.getString(0).orElseThrow());
        Assertions.assertEquals("Line 2", lore.getString(1).orElseThrow());
        Assertions.assertEquals("TEST", tag.getCompound("ExtraAttributes").orElseThrow().getString("id").orElseThrow());
    }

    @Test
    void parsesPrimitiveSuffixesBooleansAndOverflowFallback() throws CommandSyntaxException {
        var tag = LegacyNbtParser.parse(
            "{b:12b,s:320s,i:-42,l:9000000000L,f:1.5f,d:2.5d,imp:3.25,t:true,fa:false,ovf:99999999999999999999999}");

        Assertions.assertEquals(ByteTag.valueOf((byte) 12), tag.get("b"));
        Assertions.assertEquals(ShortTag.valueOf((short) 320), tag.get("s"));
        Assertions.assertEquals(IntTag.valueOf(-42), tag.get("i"));
        Assertions.assertEquals(LongTag.valueOf(9_000_000_000L), tag.get("l"));
        Assertions.assertEquals(FloatTag.valueOf(1.5f), tag.get("f"));
        Assertions.assertEquals(DoubleTag.valueOf(2.5d), tag.get("d"));
        Assertions.assertEquals(DoubleTag.valueOf(3.25d), tag.get("imp"));
        Assertions.assertEquals(ByteTag.ONE, tag.get("t"));
        Assertions.assertEquals(ByteTag.ZERO, tag.get("fa"));
        Assertions.assertEquals(StringTag.valueOf("99999999999999999999999"), tag.get("ovf"));
    }

    @Test
    void parsesTypedPrimitiveArraysAndUnindexedLists() throws CommandSyntaxException {
        var tag = LegacyNbtParser.parse("{bytes:[B;1b,2b],ints:[I;10,20],longs:[L;100L,200L],plain:[\"a\",\"b\"]}");

        Assertions.assertArrayEquals(new byte[]{1, 2}, ((ByteArrayTag) tag.get("bytes")).getAsByteArray());
        Assertions.assertArrayEquals(new int[]{10, 20}, ((IntArrayTag) tag.get("ints")).getAsIntArray());
        Assertions.assertArrayEquals(new long[]{100L, 200L}, ((LongArrayTag) tag.get("longs")).getAsLongArray());
        var plain = (ListTag) tag.get("plain");
        Assertions.assertEquals(2, plain.size());
        Assertions.assertEquals("a", plain.getString(0).orElseThrow());
        Assertions.assertEquals("b", plain.getString(1).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{a:1} trailing",
        "{:1}",
        "{a:}",
        "{list:[1,\"mixed\"]}",
        "{arr:[X;1,2]}",
        "{arr:[I;1,\"bad\"]}",
        "{unclosed:1"
    })
    void rejectsMalformedLegacyNbt(String input) {
        Assertions.assertThrows(CommandSyntaxException.class, () -> LegacyNbtParser.parse(input));
    }
}
