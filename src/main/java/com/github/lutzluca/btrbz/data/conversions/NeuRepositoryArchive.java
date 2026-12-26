package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.data.neu.NeuArchiveZip;
import com.github.lutzluca.btrbz.data.neu.NeuIdCandidates;
import com.github.lutzluca.btrbz.data.neu.NeuRepositoryClient;
import com.github.lutzluca.btrbz.utils.Utils;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import lombok.extern.slf4j.Slf4j;

/** Reads NotEnoughUpdates repository archives into Bazaar conversion entries via the shared client. */
@Slf4j
final class NeuRepositoryArchive {

    private static final Gson GSON = new Gson();

    // Explicit overrides for active Bazaar product ids that cannot be matched via direct NEU items,
    // constants/bazaarstocks.json, colon-to-hyphen normalization, or ENCHANTMENT_<NAME>_<LVL> -> <NAME>;<LVL>.
    private static final Map<String, String> STATIC_NEU_ALIASES = Map.of();

    private NeuRepositoryArchive() {}

    static String fetchHeadCommit(NeuRepositoryClient client, boolean bypassTtl) throws ConversionRefreshException {
        try {
            return client.fetchHeadCommit(bypassTtl);
        } catch (IOException err) {
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuCommit, err.getMessage(), err);
        }
    }

    static Map<String, ConversionProductEntry> fetchEntries(
        NeuRepositoryClient client,
        String commit,
        Set<String> productIds,
        int maxDataVersion,
        int logSampleLimit
    ) throws ConversionRefreshException {
        try {
            return client.withArchive(
                commit,
                (archive, _) -> readEntriesFromArchive(archive, commit, productIds, maxDataVersion, logSampleLimit));
        } catch (IOException err) {
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuZip, err.getMessage(), err);
        }
    }

    static Map<String, ConversionProductEntry> readEntriesFromArchive(
        NeuArchiveZip archive,
        String commit,
        Set<String> productIds,
        int maxDataVersion,
        int logSampleLimit
    ) throws IOException {
        var stockEntry = archive.entry("constants/bazaarstocks.json")
            .orElseThrow(() -> new IOException("NEU zip did not contain constants/bazaarstocks.json"));

        var stocks = readBazaarStocks(archive, stockEntry);
        var stockIds = new HashMap<String, String>();
        for (var stock : stocks) {
            if (stock != null && stock.stock != null && stock.id != null) {
                stockIds.put(stock.stock, stock.id);
            }
        }

        var overlaysByNeuId = archive.overlaysByNeuId();
        var productEntries = new LinkedHashMap<String, ConversionProductEntry>();
        var derivedFallbackExamples = new ArrayList<String>();
        var staticAliasCount = 0;
        var processed = 0;
        for (var productId : new TreeSet<>(productIds)) {
            var productEntry = resolveEntry(
                archive,
                overlaysByNeuId,
                stockIds,
                productId,
                maxDataVersion);
            if (productEntry.isEmpty()) {
                continue;
            }

            productEntries.put(productId, productEntry.get());

            if (productEntry.get().source() instanceof ProductNameSource.Derived
                && derivedFallbackExamples.size() < logSampleLimit) {
                derivedFallbackExamples.add("%s -> %s".formatted(productId, productEntry.get().strippedName()));
            }
            if (STATIC_NEU_ALIASES.containsKey(productId)) {
                staticAliasCount++;
            }
            processed++;
            if (processed % 250 == 0) {
                log.debug(
                    "Processed {}/{} Bazaar products from the NEU repository",
                    processed,
                    productIds.size());
            }
        }

        log.debug(
            "Read {} Bazaar conversion entries from NEU commit {} "
                + "(overlays={}, legacy={}, staticAliases={})",
            productEntries.size(),
            commit,
            productEntries.values().stream().filter(entry -> entry.itemStack() != null).count(),
            productEntries.values().stream().filter(entry -> entry.legacyItemStack() != null).count(),
            staticAliasCount);
        if (!derivedFallbackExamples.isEmpty()) {
            log.info(
                "Derived Bazaar conversion names used during refresh; sample: {}",
                derivedFallbackExamples);
        }
        return productEntries;
    }

    private static Optional<ConversionProductEntry> resolveEntry(
        NeuArchiveZip archive,
        Map<String, List<NeuArchiveZip.OverlayEntry>> overlaysByNeuId,
        Map<String, String> stockIds,
        String productId,
        int maxDataVersion
    ) throws IOException {
        for (var candidateNeuId : NeuIdCandidates.candidatesForId(productId, stockIds)) {
            var entry = tryNeuId(archive, overlaysByNeuId, productId, candidateNeuId, maxDataVersion);
            if (entry.isPresent()) {
                return entry;
            }
        }

        if (productId.indexOf(':') >= 0) {
            var hyphenNeuId = productId.replace(':', '-');
            var hyphenEntry = tryNeuId(archive, overlaysByNeuId, productId, hyphenNeuId, maxDataVersion);
            if (hyphenEntry.isPresent()) {
                return hyphenEntry;
            }
        }

        var aliasNeuId = STATIC_NEU_ALIASES.get(productId);
        if (aliasNeuId != null) {
            var aliasEntry = tryNeuId(archive, overlaysByNeuId, productId, aliasNeuId, maxDataVersion);
            if (aliasEntry.isPresent()) {
                return aliasEntry;
            }
        }

        return derivedEnchantmentEntry(archive, overlaysByNeuId, productId, maxDataVersion);
    }

    private static Optional<ConversionProductEntry> tryNeuId(
        NeuArchiveZip archive,
        Map<String, List<NeuArchiveZip.OverlayEntry>> overlaysByNeuId,
        String productId,
        String neuId,
        int maxDataVersion
    ) throws IOException {
        var itemEntry = archive.entry("items/" + neuId + ".json");
        if (itemEntry.isEmpty()) {
            return Optional.empty();
        }
        return entryFromItem(archive, itemEntry.get(), overlaysByNeuId, productId, neuId, maxDataVersion);
    }

    private static Optional<ConversionProductEntry> entryFromItem(
        NeuArchiveZip archive,
        ZipEntry itemEntry,
        Map<String, List<NeuArchiveZip.OverlayEntry>> overlaysByNeuId,
        String productId,
        String neuId,
        int maxDataVersion
    ) throws IOException {
        var itemStack = readProductStack(
            archive,
            overlaysByNeuId,
            neuId,
            productId.startsWith("ENCHANTMENT_") ? "ENCHANTED_BOOK" : null,
            maxDataVersion).orElse(null);
        return readNeuItemData(archive, itemEntry)
            .map(item -> new ConversionProductEntry(
                item.formattedName(),
                new ProductNameSource.Neu(neuId),
                itemStack,
                item.legacyStack()));
    }

    private static Optional<ConversionProductEntry> derivedEnchantmentEntry(
        NeuArchiveZip archive,
        Map<String, List<NeuArchiveZip.OverlayEntry>> overlaysByNeuId,
        String productId,
        int maxDataVersion
    ) throws IOException {
        var itemStack = readProductStack(
            archive,
            overlaysByNeuId,
            "ENCHANTED_BOOK",
            null,
            maxDataVersion).orElse(null);
        return deriveEnchantmentDisplayName(productId)
            .map(name -> new ConversionProductEntry(name, new ProductNameSource.Derived(), itemStack));
    }

    static Optional<String> neuEnchantmentId(String productId) {
        return NeuIdCandidates.neuEnchantmentId(productId);
    }

    static Optional<String> deriveEnchantmentDisplayName(String productId) {
        return NeuIdCandidates.parseEnchantmentProductId(productId).map(parsed -> {
            var name = ConversionNames.titleCase(parsed.rawName().replace('_', ' '));
            var formattedLevel = parsed.level() == 0 ? "0" : ConversionNames.toRoman(parsed.level());
            return name + " " + formattedLevel;
        });
    }

    private static Optional<ProductStackData> readProductStack(
        NeuArchiveZip archive,
        Map<String, List<NeuArchiveZip.OverlayEntry>> overlaysByNeuId,
        String neuId,
        String fallbackNeuId,
        int maxDataVersion
    ) throws IOException {
        var selected = selectItemOverlay(overlaysByNeuId.get(neuId), maxDataVersion);
        if (selected.isEmpty() && fallbackNeuId != null) {
            selected = selectItemOverlay(overlaysByNeuId.get(fallbackNeuId), maxDataVersion);
        }
        if (selected.isEmpty()) {
            return Optional.empty();
        }

        var overlay = selected.get();
        var stackSnbt = archive.readEntryUtf8(overlay.entry());
        return Optional.of(new ProductStackData(overlay.dataVersion(), stackSnbt));
    }

    private static Optional<NeuArchiveZip.OverlayEntry> selectItemOverlay(
        List<NeuArchiveZip.OverlayEntry> overlays,
        int maxDataVersion
    ) {
        if (overlays == null || overlays.isEmpty()) {
            return Optional.empty();
        }
        return overlays.stream()
            .filter(overlay -> overlay.dataVersion() <= maxDataVersion)
            .max((first, second) -> Integer.compare(first.dataVersion(), second.dataVersion()));
    }

    private static List<BazaarStock> readBazaarStocks(NeuArchiveZip archive, ZipEntry entry) throws IOException {
        var json = archive.readEntryUtf8(entry);
        List<BazaarStock> stocks = GSON.fromJson(json, new TypeToken<List<BazaarStock>>() {
        }.getType());
        return stocks == null ? List.of() : stocks;
    }

    private static Optional<NeuItemData> readNeuItemData(NeuArchiveZip archive, ZipEntry entry) throws IOException {
        var json = archive.readEntryUtf8(entry);
        var item = GSON.fromJson(json, JsonObject.class);
        if (item == null) {
            return Optional.empty();
        }

        var displayName = item.has("displayname")
            ? item.get("displayname").getAsString()
            : "";
        var formattedName = displayName;
        if (Utils.cleanDisplayName(displayName).equals("Enchanted Book")) {
            formattedName = null;
            if (item.has("lore") && item.get("lore").isJsonArray()) {
                for (var lineElement : item.getAsJsonArray("lore")) {
                    var rawLine = lineElement.getAsString();
                    var stripped = Utils.cleanDisplayName(rawLine);
                    if (stripped.isBlank() || stripped.equals("Combinable in Anvil")) {
                        continue;
                    }
                    formattedName = formatEnchantedBookName(displayName, rawLine);
                    break;
                }
            }
        }

        if (formattedName == null || Utils.cleanDisplayName(formattedName).isBlank()) {
            return Optional.empty();
        }

        LegacyProductStackData legacyStack = null;
        if (item.has("itemid") && item.has("nbttag")) {
            var itemId = item.get("itemid").getAsString();
            var nbtTag = item.get("nbttag").getAsString();
            int damage = item.has("damage") ? item.get("damage").getAsInt() : 0;
            if (!itemId.isBlank() && !nbtTag.isBlank()) {
                legacyStack = new LegacyProductStackData(itemId, damage, nbtTag);
            }
        }
        return Optional.of(new NeuItemData(formattedName, legacyStack));
    }

    static String formatEnchantedBookName(String genericBookName, String rawLoreName) {
        var strippedName = Utils.cleanDisplayName(rawLoreName);
        if (strippedName.isBlank()) {
            return "";
        }

        // NEU stores Bazaar enchantment books as a generic "Enchanted Book" item plus the
        // enchantment name in lore. For normal enchantments that lore name is always legacy
        // color code 9, even when the real Bazaar item rarity is common/uncommon/etc.
        // The generic book display name carries that rarity color, so borrow its leading
        // formatting only for the generic blue lore path. Non-blue lore names, mostly
        // ultimate enchantments like Bank/Chimera, carry deliberate formatting and stay as-is.
        if (startsWithLegacyColor(rawLoreName, '9')) {
            var genericPrefix = leadingLegacyFormats(genericBookName);
            return genericPrefix.isEmpty() ? strippedName : genericPrefix + strippedName;
        }

        return rawLoreName;
    }

    private static boolean startsWithLegacyColor(String value, char code) {
        return value != null
            && value.length() >= 2
            && value.charAt(0) == '§'
            && Character.toLowerCase(value.charAt(1)) == Character.toLowerCase(code);
    }

    private static String leadingLegacyFormats(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }

        var prefix = new StringBuilder();
        for (var i = 0; i + 1 < value.length(); i += 2) {
            if (value.charAt(i) != '§' || !isLegacyFormattingCode(value.charAt(i + 1))) {
                break;
            }
            prefix.append(value, i, i + 2);
        }
        return prefix.toString();
    }

    private static boolean isLegacyFormattingCode(char code) {
        return "0123456789abcdefklmnor".indexOf(Character.toLowerCase(code)) >= 0;
    }

    private static final class BazaarStock {
        String stock;
        String id;
    }

    private record NeuItemData(String formattedName, LegacyProductStackData legacyStack) {}
}
