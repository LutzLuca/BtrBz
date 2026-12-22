package com.github.lutzluca.btrbz.data;

import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.InstaBuy;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.InstaSell;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.OrderFilled;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.OrderFlipped;
import com.github.lutzluca.btrbz.data.BazaarMessageDispatcher.BazaarMessage.OrderSetup;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.ExpiredOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.FilledOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderInfo.UnfilledOrderInfo;
import com.github.lutzluca.btrbz.data.OrderModels.OrderType;
import com.github.lutzluca.btrbz.data.OrderModels.OutstandingOrderInfo;
import com.github.lutzluca.btrbz.utils.GameUtils;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

@Slf4j
public final class OrderInfoParser {

    private OrderInfoParser() {}

    public static Optional<BazaarMessage> parseBazaarMessage(String bazaarMsg) {
        if (bazaarMsg == null || !bazaarMsg.startsWith("[Bazaar]")) {
            return Optional.empty();
        }

        var msg = bazaarMsg.replace("[Bazaar]", "").trim();

        if (msg.endsWith("was filled!") || msg.endsWith("was filled! [Go To Orders]")) {
            return parseMessage("filled order", msg, () -> parseFilledOrderMessage(msg));
        }

        if (msg.contains("Setup!")) {
            return parseMessage("setup order", msg, () -> parseSetupOrderMessage(msg));
        }

        if (msg.startsWith("Bought") || msg.startsWith("Sold")) {
            return parseMessage("insta order", msg, () -> parseInstaOrderMessage(msg));
        }

        if (msg.startsWith("Order Flipped!")) {
            return parseMessage("flipped order", msg, () -> parseFlippedOrderMessage(msg));
        }

        log.trace("Unhandled bazaar message format: '{}'", msg);
        return Optional.empty();
    }

    private static Optional<BazaarMessage> parseMessage(
        String ctx,
        String msg,
        Supplier<BazaarMessage> parser
    ) {
        try {
            return Optional.of(parser.get());
        } catch (IllegalArgumentException err) {
            logParseError(ctx, msg, err);
            return Optional.empty();
        }
    }

    private static void logParseError(String ctx, String msg, Throwable err) {
        log.warn("Failed to parse {}: '{}'", ctx, msg, err);
    }

    private static ParsedItem parseItemWithValue(String fragment, String ctx) {
        // e.g. "12x Enchanted Diamond for 230,123 coins."
        var parts = fragment.split(" for ", 2);
        if (parts.length != 2) {
            throw new IllegalArgumentException(ctx + ": missing 'for' in '" + fragment + "'");
        }

        var volumeAndName = parts[0].trim();
        var pricePart = parts[1]
            .trim()
            .replace("coins.", "")
            .replace("coins!", "")
            .replace("coins of total expected profit.", "")
            .trim();

        var parsedVolume = parseVolume(volumeAndName, ctx);
        var price = Utils
            .parseUsFormattedNumber(pricePart)
            .orElseThrow(() -> new IllegalArgumentException(ctx + ": invalid price in '" + fragment + "'"));

        return new ParsedItem(parsedVolume.volume, parsedVolume.productName, price.doubleValue());
    }

    private static ParsedVolume parseVolume(String fragment, String ctx) {
        // "12x Enchanted Diamond"
        var xSplit = fragment.split("x", 2);
        if (xSplit.length != 2) {
            throw new IllegalArgumentException(ctx + ": missing 'x' in '" + fragment + "'");
        }

        var volume = Utils
            .parseUsFormattedNumber(xSplit[0].trim())
            .orElseThrow(() -> new IllegalArgumentException(ctx + ": invalid volume in '" + fragment + "'"));

        var product = xSplit[1].trim();
        return new ParsedVolume(volume.intValue(), product);
    }

    private static BazaarMessage parseSetupOrderMessage(String msg) {
        // "Buy Order Setup! 12x Enchanted Diamond for 431,123 coins."
        var parts = msg.split("!", 2);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Setup message: missing '!' in '" + msg + "'");
        }

        var header = parts[0].trim(); // "Buy Order Setup" or "Sell Offer Setup"
        var body = parts[1].trim();

        var type = switch (header) {
            case "Buy Order Setup" -> OrderType.Buy;
            case "Sell Offer Setup" -> OrderType.Sell;
            default ->
                throw new IllegalArgumentException("Setup message: unknown type '" + header + "'");
        };

        var parsed = parseItemWithValue(body, "Setup message");
        return new OrderSetup(type, parsed.volume, parsed.productName, parsed.value);
    }

    private static BazaarMessage parseFilledOrderMessage(String msg) {
        // "Your Buy Order for 12x Enchanted Diamond was filled!"
        var forSplit = msg.split(" for ", 2);
        if (forSplit.length != 2) {
            throw new IllegalArgumentException("Filled order: missing 'for' in '" + msg + "'");
        }

        var typePart = forSplit[0].trim();
        var orderType = switch (typePart) {
            case "Your Buy Order" -> OrderType.Buy;
            case "Your Sell Offer" -> OrderType.Sell;
            default ->
                throw new IllegalArgumentException("Filled order: unknown type '" + typePart + "'");
        };

        var fragment = forSplit[1].replaceFirst("was filled!.*", "").trim();
        var parsed = parseVolume(fragment, "Filled order");

        return new OrderFilled(orderType, parsed.volume, parsed.productName);
    }

    private static BazaarMessage parseInstaOrderMessage(String msg) {
        // "Bought 12x Enchanted Diamond for 123,521 coins!"
        var isBuy = msg.startsWith("Bought");
        var action = isBuy ? "Bought" : "Sold";
        var fragment = msg.substring(action.length()).trim();

        var parsed = parseItemWithValue(fragment, "Insta " + action);
        return isBuy
            ? new InstaBuy(parsed.volume, parsed.productName, parsed.value)
            : new InstaSell(parsed.volume, parsed.productName, parsed.value);
    }

    private static BazaarMessage parseFlippedOrderMessage(String msg) {
        // "Order Flipped! 3x Enchanted Sugar for 123,521 coins of total expected profit."
        var parts = msg.split("!", 2);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Flipped order: missing '!' in '" + msg + "'");
        }

        var body = parts[1].trim();
        var parsed = parseItemWithValue(body, "Flipped order");

        return new OrderFlipped(parsed.volume, parsed.productName, parsed.value);
    }

    public static Optional<OrderInfo> parseOrderInfo(ItemStack item, int slotIdx) {
        if (item == null || item.isEmpty()) {
            return Optional.empty();
        }
        return parseOrderInfo(item.getHoverName().getString(), GameUtils.getLore(item), slotIdx);
    }

    public static Optional<OrderInfo> parseOrderInfo(ItemStack item, int slotIdx, BazaarData bazaarData) {
        var parsed = parseOrderInfo(item, slotIdx);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        var info = parsed.get();
        try {
            return Optional.of(info.withProduct(bazaarData.resolveProduct(
                item,
                info.uiProductName(),
                formattedProductNameFromOrderTitle(item.getHoverName(), info.uiProductName()).orElse(null))));
        } catch (RuntimeException err) {
            log.warn("Failed to resolve product for order '{}'", info.uiProductName(), err);
            return Optional.empty();
        }
    }

    static Optional<OrderInfo> parseOrderInfo(String title, List<String> lore, int slotIdx) {
        // name: {type} {productName}
        // lore lines:
        // Worth {roundedFormattedTotal} coins
        // Blank
        // Order amount / Offer amount: {volume}x
        // Partial: Filled: {compactFilledAmount}/{compactVolume} ({filledPercentage}%)
        // Complete: Filled: {compactFilledAmount}/{compactVolume} 100%!
        // Blank
        // Price per unit: {pricePerUnit} coins
        // ...
        // You have {unclaimed} of ... to claim
        // ...
        if (title == null || lore == null) {
            return Optional.empty();
        }
        var orderInfo = Utils.stripFormattingCodes(title).split(" ", 2);
        if (orderInfo.length != 2) {
            return Optional.empty();
        }

        var orderTypeResult = OrderType.tryFrom(orderInfo[0]);
        if (orderTypeResult.isEmpty()) {
            return Optional.empty();
        }

        var productName = orderInfo[1].trim();
        var additionalInfo = getAdditionalOrderInfo(lore);
        if (additionalInfo.isEmpty()) {
            return Optional.empty();
        }

        var details = additionalInfo.get();
        // Fully filled orders can still be flipped after expiry. Filled status takes precedence
        // so consumers retain flip eligibility and gold highlighting.
        if (details.filled) {
            return Optional.of(new FilledOrderInfo(
                ProductIdentity.fromName(productName),
                productName,
                orderTypeResult.get(),
                details.volume,
                details.pricePerUnit,
                details.filledAmount,
                details.unclaimed,
                slotIdx));
        }
        if (details.expired) {
            return Optional.of(new ExpiredOrderInfo(
                ProductIdentity.fromName(productName),
                productName,
                orderTypeResult.get(),
                details.volume,
                details.pricePerUnit,
                details.filledAmount,
                details.unclaimed,
                slotIdx));
        }

        return Optional.of(new UnfilledOrderInfo(
            ProductIdentity.fromName(productName),
            productName,
            orderTypeResult.get(),
            details.volume,
            details.pricePerUnit,
            details.filledAmount,
            details.unclaimed,
            slotIdx));
    }

    static Optional<OrderDetails> getAdditionalOrderInfo(List<String> lore) {
        Double pricePerUnit = null;
        Integer volume = null;
        Double filledPercentage = null;
        Integer exactFilledAmount = null;
        long unclaimed = 0;
        boolean expired = false;

        for (String rawLine : lore) {
            String line = Utils.stripFormattingCodes(rawLine).trim();
            if (line.isEmpty()) {
                continue;
            }

            if (line.equals("Expired!")) {
                expired = true;
            } else if (pricePerUnit == null && line.startsWith("Price per unit:")) {
                var parsed = Utils.parseUsFormattedNumber(line
                    .replace("Price per unit:", "")
                    .replace("coins", "")
                    .trim());
                if (parsed.isEmpty()) {
                    return Optional.empty();
                }
                pricePerUnit = parsed.get().doubleValue();
            } else if (volume == null && (line.startsWith("Order amount:") || line.startsWith(
                "Offer amount:"))) {
                var parsed = Utils.parseUsFormattedNumber(line
                    .replace("Order amount:", "")
                    .replace("Offer amount:", "")
                    .replaceAll("x.*", "")
                    .trim());
                if (parsed.isEmpty()) {
                    return Optional.empty();
                }
                volume = parsed.get().intValue();
            } else if (filledPercentage == null && line.startsWith("Filled:")) {
                if (line.endsWith("100%!")) {
                    filledPercentage = 100.0;
                    continue;
                }
                if (!line.endsWith("%)")) {
                    return Optional.empty();
                }

                int percentStart = line.lastIndexOf('(');
                int percentEnd = line.length() - 2;
                if (percentStart < 0 || percentStart + 1 >= percentEnd) {
                    return Optional.empty();
                }
                var parsedPercent = Utils.parseUsFormattedNumber(line.substring(percentStart + 1, percentEnd));
                if (parsedPercent.isEmpty()) {
                    return Optional.empty();
                }
                filledPercentage = parsedPercent.get().doubleValue();
                if (filledPercentage < 0 || filledPercentage > 100) {
                    return Optional.empty();
                }

                int countsStart = line.indexOf(':');
                int countsEnd = line.indexOf('/', countsStart + 1);
                if (countsStart < 0 || countsEnd < 0 || countsStart + 1 >= countsEnd) {
                    return Optional.empty();
                }
                var filledToken = line.substring(countsStart + 1, countsEnd).trim();
                if (isUnsignedInteger(filledToken)) {
                    var parsedExact = Utils.parseUsFormattedNumber(filledToken);
                    if (parsedExact.isEmpty()) {
                        return Optional.empty();
                    }
                    exactFilledAmount = parsedExact.get().intValue();
                }
            } else if (line.startsWith("You have")) {
                var trimmed = line.substring("You have".length()).trim();
                var spaceIdx = trimmed.indexOf(' ');
                if (spaceIdx <= 0) {
                    return Optional.empty();
                }
                var parsedUnclaimed = Utils.parseCompactNumber(trimmed.substring(0, spaceIdx));
                if (parsedUnclaimed.isEmpty()) {
                    return Optional.empty();
                }
                unclaimed = parsedUnclaimed.getAsLong();
            }
        }

        if (pricePerUnit == null || volume == null) {
            return Optional.empty();
        }

        // Prefer a fully parseable integer numerator. Hypixel compacts larger counts
        // (for example 3.1k/51.2k), in which case infer the amount from the displayed
        // percentage instead. The percentage is rounded and this fallback can therefore
        // be off by up to about 0.1% of the order volume (~72 items at the maximum of 71,680).
        int filledAmount;
        if (filledPercentage == null) {
            filledAmount = 0;
        } else if (exactFilledAmount != null) {
            filledAmount = exactFilledAmount;
        } else {
            filledAmount = (int) Math.round(volume * filledPercentage / 100.0);
        }
        return Optional.of(new OrderDetails(
            pricePerUnit,
            volume,
            filledAmount,
            unclaimed,
            filledPercentage != null && filledPercentage >= 100 && filledAmount >= volume,
            expired));
    }

    private static boolean isUnsignedInteger(String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (!Character.isDigit(current) && current != ',') {
                return false;
            }
        }
        return true;
    }

    public static OutstandingOrderInfo parseSetOrderItem(ItemStack item) {
        if (item == null || item.isEmpty()) {
            throw new IllegalArgumentException("Empty item");
        }

        return parseSetOrderItem(item.getHoverName().getString(), GameUtils.getLore(item));
    }

    public static OutstandingOrderInfo parseSetOrderItem(ItemStack item, BazaarData bazaarData) {
        var info = parseSetOrderItem(item);
        return info.withProduct(bazaarData.resolveProduct(
            item,
            info.uiProductName(),
            formattedProductNameFromConfirmationLore(
                GameUtils.getLoreComponents(item),
                info.uiProductName()).orElse(null)));
    }

    static Optional<String> formattedProductNameFromOrderTitle(Component title, String productName) {
        return GameUtils.matchingLegacySuffix(title, productName);
    }

    static Optional<String> formattedProductNameFromConfirmationLore(List<Component> lore, String productName) {
        return lore
            .stream()
            .filter(OrderInfoParser::isConfirmationProductLine)
            .map(line -> GameUtils.matchingLegacySuffix(line, productName))
            .flatMap(Optional::stream)
            .findFirst();
    }

    private static boolean isConfirmationProductLine(Component line) {
        var strippedLine = Utils.stripFormattingCodes(line.getString()).trim();
        return strippedLine.startsWith("Order:") || strippedLine.startsWith("Selling:");
    }

    static OutstandingOrderInfo parseSetOrderItem(String title, List<String> lore) {
        // name: Buy Order / Sell Offer
        // lore lines:
        // Bazaar
        // Blank
        // Price per unit: {pricePerUnit} coins
        // Blank
        // Order / Selling: {volume}x {productName}
        // Total price / You earn: {total} coins.
        // ...
        if (title == null || lore == null) {
            throw new IllegalArgumentException("Missing confirm item title or lore");
        }
        var type = switch (Utils.stripFormattingCodes(title)) {
            case "Sell Offer" -> OrderType.Sell;
            case "Buy Order" -> OrderType.Buy;
            default -> throw new IllegalArgumentException("Unknown confirm title: " + title);
        };

        Double pricePerUnit = null;
        Integer volume = null;
        String productName = null;
        Double total = null;

        for (String rawLine : lore) {
            String line = Utils.stripFormattingCodes(rawLine).trim();
            if (line.isEmpty()) {
                continue;
            }

            if (pricePerUnit == null && line.startsWith("Price per unit:")) {
                String priceToken = line
                    .replace("Price per unit:", "")
                    .replace("coins", "")
                    .trim();
                pricePerUnit = Utils.parseUsFormattedNumber(priceToken)
                    .orElseThrow(() -> new IllegalArgumentException(
                        "Failed to parse pricePerUnit: " + priceToken))
                    .doubleValue();
            } else if (volume == null && (line.startsWith("Order:") || line.startsWith(
                "Selling:"))) {
                var part = line.substring(line.indexOf(":") + 1).trim();
                int xIdx = part.indexOf('x');
                if (xIdx <= 0) {
                    throw new IllegalArgumentException("Invalid volume line: " + line);
                }
                var volStr = part.substring(0, xIdx).trim();
                volume = Utils.parseUsFormattedNumber(volStr)
                    .orElseThrow(() -> new IllegalArgumentException("Failed to parse volume: " + volStr))
                    .intValue();
                productName = part.substring(xIdx + 1).trim();
            } else if (total == null && (line.startsWith("Total price:") || line.startsWith(
                "You earn:"))) {
                String totalToken = line
                    .replace("Total price:", "")
                    .replace("You earn:", "")
                    .replace("coins", "")
                    .trim();
                total = Utils.parseUsFormattedNumber(totalToken)
                    .orElseThrow(() -> new IllegalArgumentException("Failed to parse total: " + totalToken))
                    .doubleValue();
            }
        }

        if (pricePerUnit == null || volume == null || productName == null || total == null) {
            throw new IllegalArgumentException(
                "Could not extract all required fields from confirm item");
        }

        return new OutstandingOrderInfo(productName, type, volume, pricePerUnit, total);
    }

    private record ParsedItem(int volume, String productName, double value) {}

    private record ParsedVolume(int volume, String productName) {}

    private record OrderDetails(
        double pricePerUnit, int volume, int filledAmount, long unclaimed, boolean filled, boolean expired
    ) {}
}
