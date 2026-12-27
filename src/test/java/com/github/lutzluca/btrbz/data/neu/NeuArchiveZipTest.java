package com.github.lutzluca.btrbz.data.neu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NeuArchiveZipTest {

    @TempDir
    Path tempDir;

    @Test
    void stripsGithubRootPrefixIndexesOverlaysAndReadsAttribution() throws Exception {
        Path zipPath = this.tempDir.resolve("neu.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(zipPath), StandardCharsets.UTF_8)) {
            writeEntry(out, "NotEnoughUpdates-REPO-abc1234/items/Z_ITEM.json", "{\"internalname\":\"Z_ITEM\"}");
            writeEntry(out, "NotEnoughUpdates-REPO-abc1234/items/A_ITEM.json", "{\"internalname\":\"A_ITEM\"}");
            writeEntry(out, "NotEnoughUpdates-REPO-abc1234/itemsOverlay/4671/A_ITEM.snbt", "{id:\"minecraft:stone\"}");
            writeEntry(out, "NotEnoughUpdates-REPO-abc1234/LICENSE", "MIT License\nCopyright (c) 2020 Moulberry");
        }

        try (var archive = new NeuArchiveZip(zipPath)) {
            Assertions.assertEquals(
                List.of("items/A_ITEM.json", "items/Z_ITEM.json"),
                archive.itemJsonPaths());
            Assertions.assertEquals(1, archive.overlaysByNeuId().get("A_ITEM").size());
            Assertions.assertEquals(4671, archive.overlaysByNeuId().get("A_ITEM").getFirst().dataVersion());

            var attribution = archive.readAttribution("abc1234");
            Assertions.assertEquals(NeuAttribution.REPOSITORY, attribution.repository());
            Assertions.assertEquals(NeuAttribution.LICENSE, attribution.license());
            Assertions.assertEquals("abc1234", attribution.commit());
            Assertions.assertTrue(attribution.licenseText().contains("Moulberry"));
        }
    }

    @Test
    void rejectsPathTraversalAndDuplicateNormalizedPaths() throws Exception {
        Path traversalZip = this.tempDir.resolve("traversal.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(traversalZip), StandardCharsets.UTF_8)) {
            writeEntry(out, "NotEnoughUpdates-REPO-abc/items/../../evil.json", "{}");
        }
        Assertions.assertThrows(IOException.class, () -> new NeuArchiveZip(traversalZip));

        Path dupZip = this.tempDir.resolve("dup.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(dupZip), StandardCharsets.UTF_8)) {
            writeEntry(out, "items/A.json", "{}");
            writeEntry(out, "items/B.json", "{}");
        }
        // Rewrite the second entry name from items/B.json to items/A.json in-place (same length, valid ZIP).
        byte[] rawBytes = Files.readAllBytes(dupZip);
        String rawLatin1 = new String(rawBytes, StandardCharsets.ISO_8859_1);
        byte[] patched = rawLatin1.replace("items/B.json", "items/A.json").getBytes(StandardCharsets.ISO_8859_1);
        Files.write(dupZip, patched);
        Assertions.assertThrows(IOException.class, () -> new NeuArchiveZip(dupZip));
    }

    @Test
    void enforcesEntryCountPerEntryAndAggregateDecompressedBudgets() throws Exception {
        Path zipPath = this.tempDir.resolve("budgets.zip");
        String payload = "x".repeat(64);
        try (var out = new ZipOutputStream(Files.newOutputStream(zipPath), StandardCharsets.UTF_8)) {
            writeEntry(out, "items/A.json", payload);
            writeEntry(out, "items/B.json", payload);
            writeEntry(out, "items/C.json", payload);
        }

        // Max entry count exceeded.
        Assertions.assertThrows(IOException.class, () -> new NeuArchiveZip(zipPath, 2, 1024, 1024));

        // Single-entry byte limit exceeded.
        try (var archive = new NeuArchiveZip(zipPath, 10, 32, 1024)) {
            var entryA = archive.entry("items/A.json").orElseThrow();
            Assertions.assertThrows(IOException.class, () -> archive.readEntryUtf8(entryA));
        }

        // Aggregate decompressed byte budget exceeded across reads.
        try (var archive = new NeuArchiveZip(zipPath, 10, 128, 100)) {
            var entryA = archive.entry("items/A.json").orElseThrow();
            var entryB = archive.entry("items/B.json").orElseThrow();
            Assertions.assertEquals(payload, archive.readEntryUtf8(entryA));
            Assertions.assertThrows(IOException.class, () -> archive.readEntryUtf8(entryB));
        }
    }

    @Test
    void generatesPrioritizedNeuIdCandidatesWithoutMisinterpretingSemicolonIds() {
        var stocks = Map.of("SHARD_ABYSSAL_LANTERN", "ATTRIBUTE_SHARD_DWARVEN_SERENDIPITY;1");

        Assertions.assertEquals(
            List.of("SHARD_ABYSSAL_LANTERN", "ATTRIBUTE_SHARD_DWARVEN_SERENDIPITY;1"),
            NeuIdCandidates.candidatesForId("SHARD_ABYSSAL_LANTERN", stocks));
        Assertions.assertEquals(
            List.of("INK_SACK:3", "INK_SACK-3"),
            NeuIdCandidates.candidatesForId("INK_SACK:3", stocks));
        Assertions.assertEquals(
            List.of("ENCHANTMENT_LOOTING_5", "LOOTING;5"),
            NeuIdCandidates.candidatesForId("ENCHANTMENT_LOOTING_5", stocks));
        // Pet / shard semicolon IDs stay exact and are not rewritten as enchantments.
        Assertions.assertEquals(
            List.of("FROG;0"),
            NeuIdCandidates.candidatesForId("FROG;0", stocks));
    }

    private static void writeEntry(ZipOutputStream out, String path, String content) throws IOException {
        out.putNextEntry(new ZipEntry(path));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }
}
