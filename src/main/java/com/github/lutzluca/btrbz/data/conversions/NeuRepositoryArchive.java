package com.github.lutzluca.btrbz.data.conversions;

import com.github.lutzluca.btrbz.utils.Utils;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.extern.slf4j.Slf4j;

/** Downloads and parses NotEnoughUpdates repository archives into Bazaar conversion entries. */
@Slf4j
final class NeuRepositoryArchive {

    private static final Gson GSON = new Gson();
    private static final Duration ZIP_REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final int MAX_ROMAN_LEVEL = 3999;
    private static final URI NEU_COMMIT_URI = URI.create(
        "https://api.github.com/repos/NotEnoughUpdates/NotEnoughUpdates-REPO/commits/master");
    private static final String NEU_ZIP_URL = "https://github.com/NotEnoughUpdates/NotEnoughUpdates-"
        + "REPO/archive/%s.zip";

    // Explicit overrides for active Bazaar product ids that cannot be matched via direct NEU items,
    // constants/bazaarstocks.json, colon-to-hyphen normalization, or ENCHANTMENT_<NAME>_<LVL> -> <NAME>;<LVL>.
    private static final Map<String, String> STATIC_NEU_ALIASES = Map.of();

    private NeuRepositoryArchive() {}

    static String fetchHeadCommit(HttpClient httpClient) throws ConversionRefreshException {
        try {
            var body = BazaarCatalogClient.fetchJsonString(
                httpClient, NEU_COMMIT_URI, ConversionRefreshException.Phase.NeuCommit);
            var root = GSON.fromJson(body, JsonObject.class);
            if (root == null || !root.has("sha")) {
                throw new IOException("Invalid NEU commit response");
            }
            return root.get("sha").getAsString();
        } catch (IOException err) {
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuCommit, err.getMessage(), err);
        }
    }

    static Map<String, ConversionProductEntry> fetchEntries(
        HttpClient httpClient,
        String commit,
        Set<String> productIds,
        int maxDataVersion,
        int logSampleLimit
    ) throws ConversionRefreshException {
        Path zipPath;
        try {
            zipPath = Files.createTempFile("btrbz-neu-", ".zip");
        } catch (IOException err) {
            throw new ConversionRefreshException(
                ConversionRefreshException.Phase.NeuZip,
                "Failed to create temporary NEU zip file",
                err);
        }

        try {
            log.info("Downloading NEU repository archive for commit {}", commit);
            var req = BazaarCatalogClient.baseRequest(URI.create(String.format(NEU_ZIP_URL, commit)))
                .timeout(ZIP_REQUEST_TIMEOUT)
                .setHeader("Accept", "application/zip, application/octet-stream")
                .GET()
                .build();
            var resp = httpClient.send(req, HttpResponse.BodyHandlers.ofFile(zipPath));
            if (resp.statusCode() != 200) {
                throw new IOException("Failed to download NEU zip: HTTP " + resp.statusCode());
            }
            log.debug("Downloaded NEU repository archive ({} bytes)", Files.size(zipPath));

            try (var zip = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
                return readEntriesFromZip(zip, commit, productIds, maxDataVersion, logSampleLimit);
            }
        } catch (IOException err) {
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuZip, err.getMessage(), err);
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
            throw new ConversionRefreshException(ConversionRefreshException.Phase.NeuZip, err.getMessage(), err);
        } finally {
            try {
                Files.deleteIfExists(zipPath);
            } catch (IOException err) {
                log.warn("Failed to delete temporary NEU zip {}", zipPath, err);
            }
        }
    }

    private static Map<String, ConversionProductEntry> readEntriesFromZip(
        ZipFile zip,
        String commit,
        Set<String> productIds,
        int maxDataVersion,
        int logSampleLimit
    ) throws IOException {
        var zipIndex = indexZip(zip);
        var entriesBySuffix = zipIndex.entriesBySuffix();
        var overlaysByNeuId = zipIndex.overlaysByNeuId();
        var stockEntry = entriesBySuffix.get("constants/bazaarstocks.json");
        if (stockEntry == null) {
            throw new IOException("NEU zip did not contain constants/bazaarstocks.json");
        }

        var stocks = readBazaarStocks(zip, stockEntry);
        var stockIds = new HashMap<String, String>();
        for (var stock : stocks) {
            if (stock.stock != null && stock.id != null) {
                stockIds.put(stock.stock, stock.id);
            }
        }

        var productEntries = new LinkedHashMap<String, ConversionProductEntry>();
        var derivedFallbackExamples = new ArrayList<String>();
        var staticAliasCount = 0;
        var processed = 0;
        for (var productId : new TreeSet<>(productIds)) {
            var productEntry = resolveEntry(
                zip,
                entriesBySuffix,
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
        ZipFile zip,
        Map<String, ZipEntry> entriesBySuffix,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        Map<String, String> stockIds,
        String productId,
        int maxDataVersion
    ) throws IOException {
        var directEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, productId, maxDataVersion);
        if (directEntry.isPresent()) {
            return directEntry;
        }

        var stockNeuId = stockIds.get(productId);
        if (stockNeuId != null && !stockNeuId.isBlank()) {
            var stockEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, stockNeuId, maxDataVersion);
            if (stockEntry.isPresent()) {
                return stockEntry;
            }
        }

        if (productId.indexOf(':') >= 0) {
            var hyphenNeuId = productId.replace(':', '-');
            var hyphenEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, hyphenNeuId, maxDataVersion);
            if (hyphenEntry.isPresent()) {
                return hyphenEntry;
            }
        }

        var enchantmentNeuId = neuEnchantmentId(productId);
        if (enchantmentNeuId.isPresent()) {
            var enchantmentEntry = tryNeuId(
                zip,
                entriesBySuffix,
                overlaysByNeuId,
                productId,
                enchantmentNeuId.get(),
                maxDataVersion);
            if (enchantmentEntry.isPresent()) {
                return enchantmentEntry;
            }
        }

        var aliasNeuId = STATIC_NEU_ALIASES.get(productId);
        if (aliasNeuId != null) {
            var aliasEntry = tryNeuId(zip, entriesBySuffix, overlaysByNeuId, productId, aliasNeuId, maxDataVersion);
            if (aliasEntry.isPresent()) {
                return aliasEntry;
            }
        }

        return derivedEnchantmentEntry(zip, overlaysByNeuId, productId, maxDataVersion);
    }

    private static Optional<ConversionProductEntry> tryNeuId(
        ZipFile zip,
        Map<String, ZipEntry> entriesBySuffix,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        String productId,
        String neuId,
        int maxDataVersion
    ) throws IOException {
        var itemEntry = entriesBySuffix.get("items/" + neuId + ".json");
        if (itemEntry == null) {
            return Optional.empty();
        }
        return entryFromItem(zip, itemEntry, overlaysByNeuId, productId, neuId, maxDataVersion);
    }

    private static Optional<ConversionProductEntry> entryFromItem(
        ZipFile zip,
        ZipEntry itemEntry,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        String productId,
        String neuId,
        int maxDataVersion
    ) throws IOException {
        var itemStack = readProductStack(
            zip,
            overlaysByNeuId,
            neuId,
            productId.startsWith("ENCHANTMENT_") ? "ENCHANTED_BOOK" : null,
            maxDataVersion).orElse(null);
        return readNeuItemData(zip, itemEntry)
            .map(item -> new ConversionProductEntry(
                item.formattedName(),
                new ProductNameSource.Neu(neuId),
                itemStack,
                item.legacyStack()));
    }

    private static Optional<ConversionProductEntry> derivedEnchantmentEntry(
        ZipFile zip,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
        String productId,
        int maxDataVersion
    ) throws IOException {
        var itemStack = readProductStack(
            zip,
            overlaysByNeuId,
            "ENCHANTED_BOOK",
            null,
            maxDataVersion).orElse(null);
        return deriveEnchantmentDisplayName(productId)
            .map(name -> new ConversionProductEntry(name, new ProductNameSource.Derived(), itemStack));
    }

    static Optional<String> neuEnchantmentId(String productId) {
        return parseEnchantmentProductId(productId)
            .map(parsed -> parsed.rawName() + ";" + parsed.level());
    }

    static Optional<String> deriveEnchantmentDisplayName(String productId) {
        return parseEnchantmentProductId(productId).map(parsed -> {
            var name = ConversionNames.titleCase(parsed.rawName().replace('_', ' '));
            var formattedLevel = parsed.level() == 0 ? "0" : ConversionNames.toRoman(parsed.level());
            return name + " " + formattedLevel;
        });
    }

    private static Optional<ParsedEnchantmentId> parseEnchantmentProductId(String productId) {
        if (productId == null || !productId.startsWith("ENCHANTMENT_")) {
            return Optional.empty();
        }

        var withoutPrefix = productId.substring("ENCHANTMENT_".length());
        var delimiter = withoutPrefix.lastIndexOf('_');
        if (delimiter <= 0 || delimiter == withoutPrefix.length() - 1) {
            return Optional.empty();
        }

        var levelText = withoutPrefix.substring(delimiter + 1);
        if (levelText.chars().anyMatch(ch -> !Character.isDigit(ch))) {
            return Optional.empty();
        }

        int level;
        try {
            level = Integer.parseInt(levelText);
        } catch (NumberFormatException _) {
            return Optional.empty();
        }

        if (level < 0 || level > MAX_ROMAN_LEVEL) {
            return Optional.empty();
        }

        return Optional.of(new ParsedEnchantmentId(withoutPrefix.substring(0, delimiter), level));
    }

    private static ZipIndex indexZip(ZipFile zip) {
        var entries = new HashMap<String, ZipEntry>();
        var overlays = new HashMap<String, List<ItemOverlayEntry>>();
        var enumeration = zip.entries();
        while (enumeration.hasMoreElements()) {
            var entry = enumeration.nextElement();
            var name = entry.getName();

            var overlayIdx = name.indexOf("itemsOverlay/");
            if (overlayIdx >= 0 && name.endsWith(".snbt")) {
                var relative = name.substring(overlayIdx + "itemsOverlay/".length());
                var separator = relative.indexOf('/');
                if (separator > 0 && separator < relative.length() - 1) {
                    try {
                        var dataVersion = Integer.parseInt(relative.substring(0, separator));
                        var neuId = relative.substring(separator + 1, relative.length() - ".snbt".length());
                        overlays.computeIfAbsent(neuId, _ -> new ArrayList<>())
                            .add(new ItemOverlayEntry(dataVersion, entry));
                    } catch (NumberFormatException err) {
                        log.debug("Ignoring NEU item overlay with invalid data version: {}", name, err);
                    }
                }
                continue;
            }

            var constantsIdx = name.indexOf("constants/");
            if (constantsIdx >= 0) {
                entries.put(name.substring(constantsIdx), entry);
                continue;
            }

            var itemIdx = name.indexOf("items/");
            if (itemIdx >= 0) {
                entries.put(name.substring(itemIdx), entry);
            }
        }
        return new ZipIndex(entries, overlays);
    }

    private static Optional<ProductStackData> readProductStack(
        ZipFile zip,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId,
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
        try (var stream = zip.getInputStream(overlay.entry())) {
            var stackSnbt = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return Optional.of(new ProductStackData(overlay.dataVersion(), stackSnbt));
        }
    }

    private static Optional<ItemOverlayEntry> selectItemOverlay(
        List<ItemOverlayEntry> overlays,
        int maxDataVersion
    ) {
        if (overlays == null || overlays.isEmpty()) {
            return Optional.empty();
        }
        return overlays.stream()
            .filter(overlay -> overlay.dataVersion() <= maxDataVersion)
            .max((first, second) -> Integer.compare(first.dataVersion(), second.dataVersion()));
    }

    private static List<BazaarStock> readBazaarStocks(ZipFile zip, ZipEntry entry) throws IOException {
        try (Reader reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, new TypeToken<List<BazaarStock>>() {
            }.getType());
        }
    }

    private static Optional<NeuItemData> readNeuItemData(ZipFile zip, ZipEntry entry) throws IOException {
        try (Reader reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
            var item = GSON.fromJson(reader, JsonObject.class);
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

    private record ZipIndex(
        Map<String, ZipEntry> entriesBySuffix,
        Map<String, List<ItemOverlayEntry>> overlaysByNeuId
    ) {}

    private record ParsedEnchantmentId(String rawName, int level) {}

    private static final class BazaarStock {
        String stock;
        String id;
    }

    private record NeuItemData(String formattedName, LegacyProductStackData legacyStack) {}

    private record ItemOverlayEntry(int dataVersion, ZipEntry entry) {}
}
