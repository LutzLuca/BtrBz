package com.github.lutzluca.btrbz.core.iteminfo;

import com.github.lutzluca.btrbz.core.iteminfo.charts.ChartScale;
import com.github.lutzluca.btrbz.core.ui.UiStyles;
import com.github.lutzluca.btrbz.core.ui.kit.UiAlign;
import com.github.lutzluca.btrbz.core.ui.kit.UiFlow;
import com.github.lutzluca.btrbz.core.ui.kit.UiInsets;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitButton;
import com.github.lutzluca.btrbz.core.ui.kit.UiKitSurfaces;
import com.github.lutzluca.btrbz.core.ui.kit.UiLabel;
import com.github.lutzluca.btrbz.core.ui.kit.UiSizing;
import com.github.lutzluca.btrbz.core.ui.kit.UiTextBox;
import com.github.lutzluca.btrbz.core.ui.kit.UiWrappedLabel;
import com.github.lutzluca.btrbz.core.ui.style.UiTokens;
import com.github.lutzluca.btrbz.data.DepthQuote;
import com.github.lutzluca.btrbz.data.LiveProductSnapshot;
import com.github.lutzluca.btrbz.data.npc.NpcItemMetadata;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Interactive quantity depth-quote and NPC sell-value panel for Item Info.
 * Shows live order-book depth quotes (weighted cost, fees, shortfalls) alongside NPC sell value
 * for Bazaar products, and NPC sell value plus item metadata for non-Bazaar items.
 */
final class DepthQuotePanel extends UiFlow {

    private static final int MAX_QUANTITY = 10_000_000;

    private final IntConsumer onQuantityChanged;
    private final Runnable onValidityChanged;
    private final UiTextBox quantityInput;
    private final UiFlow detailsColumn;
    private final List<PresetChip> presetChips = new ArrayList<>();
    private int quantity;
    private boolean inputInvalid;

    DepthQuotePanel(int initialQuantity, IntConsumer onQuantityChanged, Runnable onValidityChanged) {
        super(Axis.VERTICAL, UiSizing.fill(), UiSizing.content());
        this.quantity = clampQuantity(initialQuantity);
        this.onQuantityChanged = Objects.requireNonNull(onQuantityChanged, "onQuantityChanged");
        this.onValidityChanged = Objects.requireNonNull(onValidityChanged, "onValidityChanged");

        var colors = UiTokens.colors();
        this.surface(UiKitSurfaces.subtleCard());
        this.padding(UiInsets.both(8, 6));
        this.gap(4);

        this.quantityInput = new UiTextBox("Qty")
            .maxLength(12)
            .value(String.valueOf(this.quantity))
            .onChanged(this::handleQuantityInput);
        this.quantityInput.sizing(UiSizing.fixed(72), UiSizing.fixed(18));

        var presetsRow = UiFlow.horizontal(UiSizing.fill(), UiSizing.content())
            .verticalAlignment(UiAlign.Vertical.CENTER)
            .gap(4)
            .child(new UiLabel(Component.literal("Quote qty"), colors.textMuted()))
            .child(this.quantityInput)
            .child(this.presetButton("1", 1))
            .child(this.presetButton("64", 64))
            .child(this.presetButton("160", 160))
            .child(this.presetButton("1k", 1_000));
        this.child(presetsRow);

        this.detailsColumn = UiFlow.vertical(UiSizing.fill(), UiSizing.content()).gap(3);
        this.child(this.detailsColumn);
        this.syncPresetSelection();
    }

    int quantity() {
        return this.quantity;
    }

    void update(
        @Nullable ItemInfoTarget target,
        boolean showBazaarQuotes,
        boolean allowInstantSell,
        boolean catalogLoaded,
        @Nullable LiveProductSnapshot live,
        Optional<NpcItemMetadata> itemMetadata,
        double sellTaxPercent,
        int maxWidth
    ) {
        this.detailsColumn.clearChildren();
        int textWidth = Math.max(120, maxWidth - 16);
        if (this.inputInvalid) {
            this.detailsColumn.child(new UiWrappedLabel(
                Component.literal("Enter a whole quantity from 1 to 10,000,000 (e.g. 64, 1k)."),
                UiTokens.colors().warning()));
            return;
        }
        Double npcSellPrice = itemMetadata.flatMap(NpcItemMetadata::npcSellPriceOptional).orElse(null);

        if (showBazaarQuotes) {
            this.appendBazaarQuotes(live, allowInstantSell, sellTaxPercent, textWidth);
            if (npcSellPrice != null) {
                this.appendNpcSellLine(npcSellPrice, textWidth);
            }
            return;
        }

        var palette = UiTokens.colors();
        if (npcSellPrice != null) {
            this.appendNpcSellLine(npcSellPrice, textWidth);
        } else if (!catalogLoaded) {
            this.detailsColumn.child(new UiLabel(
                Component.literal("NPC Sell: Loading Hypixel item catalog..."), palette.textMuted())
                    .maxWidth(textWidth));
        } else if (itemMetadata.isEmpty()) {
            this.detailsColumn.child(new UiLabel(
                Component.literal("NPC Sell: Unavailable (item not in Hypixel catalog)"), palette.textMuted())
                    .maxWidth(textWidth));
        } else {
            this.detailsColumn.child(new UiLabel(
                Component.literal("NPC Sell: Not sellable to NPCs"), palette.textMuted()).maxWidth(textWidth));
        }

        itemMetadata.ifPresent(meta -> {
            String summary = metadataSummary(meta);
            if (!summary.isEmpty()) {
                this.detailsColumn.child(new UiLabel(
                    Component.literal("Item info: " + summary), palette.textMuted()).maxWidth(textWidth));
            }
        });
    }

    private void appendBazaarQuotes(
        @Nullable LiveProductSnapshot live,
        boolean allowInstantSell,
        double sellTaxPercent,
        int textWidth
    ) {
        var palette = UiTokens.colors();
        if (live == null) {
            this.detailsColumn.child(new UiLabel(
                Component.literal("Live depth quotes unavailable while Bazaar data is paused."),
                palette.textMuted()).maxWidth(textWidth));
            return;
        }

        var buyQuote = DepthQuote.quote(live, DepthQuote.Side.InstantBuy, this.quantity, sellTaxPercent);
        this.appendQuoteRows("Insta-buy", buyQuote.orElse(null), palette.sellOffer(), textWidth);
        if (allowInstantSell) {
            var sellQuote = DepthQuote.quote(live, DepthQuote.Side.InstantSell, this.quantity, sellTaxPercent);
            this.appendQuoteRows("Insta-sell", sellQuote.orElse(null), palette.buyOrder(), textWidth);
        }
    }

    private void appendNpcSellLine(double unitPrice, int textWidth) {
        var palette = UiTokens.colors();
        double total = unitPrice * this.quantity;
        var line = Component.literal("NPC Sell " + formatCount(this.quantity) + "x: ")
            .withStyle(UiStyles.color(palette.textMuted()))
            .append(Component.literal(ChartScale.formatExactPrice(total) + " coins")
                .withStyle(UiStyles.color(palette.textPrimary())));
        if (this.quantity > 1) {
            line.append(Component.literal(" (" + ChartScale.formatExactPrice(unitPrice) + " ea)")
                .withStyle(UiStyles.color(palette.textMuted())));
        }
        this.detailsColumn.child(new UiLabel(line, palette.textPrimary()).maxWidth(textWidth));
    }

    private void appendQuoteRows(String prefix, @Nullable DepthQuote quote, int accentColor, int textWidth) {
        var palette = UiTokens.colors();
        if (quote == null) {
            this.detailsColumn.child(new UiLabel(
                Component.literal(prefix + ": No visible orders"),
                palette.textMuted()).maxWidth(textWidth));
            return;
        }

        var tooltip = buildQuoteTooltipLines(quote).stream()
            .map(line -> ClientTooltipComponent.create(line.getVisualOrderText()))
            .toList();
        var label = new UiLabel(formatQuoteSummary(prefix, quote, accentColor), palette.textPrimary())
            .maxWidth(textWidth);
        label.tooltip(tooltip);
        this.detailsColumn.child(label);

        if (quote.isPartial()) {
            var warning = new UiWrappedLabel(formatShortfallLine(quote), palette.warning());
            warning.tooltip(tooltip);
            this.detailsColumn.child(warning);
        }
    }

    static Component formatQuoteSummary(String prefix, DepthQuote quote, int accentColor) {
        var palette = UiTokens.colors();
        String qtyLabel = quote.isPartial()
            ? formatCount(quote.filledQuantity()) + "/" + formatCount(quote.requestedQuantity()) + "x"
            : formatCount(quote.requestedQuantity()) + "x";
        var text = Component.literal(prefix + " " + qtyLabel + ": ")
            .withStyle(UiStyles.color(palette.textMuted()))
            .append(Component.literal(ChartScale.formatExactPrice(quote.netTotal().doubleValue()) + " coins")
                .withStyle(style -> style.withColor(accentColor & 0xFFFFFF).withBold(true)));

        String avgLabel = quote.side() == DepthQuote.Side.InstantSell && quote.feePercent() > 0.0
            ? ChartScale.formatExactPrice(quote.effectiveUnitPrice()) + " net/ea"
            : ChartScale.formatExactPrice(quote.weightedAveragePrice()) + " avg/ea";
        var meta = new ArrayList<String>();
        meta.add(avgLabel);
        meta.add(quote.levelsConsumed() + (quote.levelsConsumed() == 1 ? " lvl" : " lvls"));
        if (quote.slippagePercent() >= 0.05) {
            meta.add(String.format(Locale.ROOT, "%.1f%% slip", quote.slippagePercent()));
        }
        if (quote.side() == DepthQuote.Side.InstantSell && quote.feePercent() > 0.0) {
            meta.add(formatPercent(quote.feePercent()) + "% tax");
        }
        text.append(Component.literal(" (" + String.join(", ", meta) + ")")
            .withStyle(UiStyles.color(palette.textSecondary())));
        return text;
    }

    static Component formatShortfallLine(DepthQuote quote) {
        String detail = switch (quote.coverage()) {
            case PartialHiddenDepth -> "visible top-30 depth ran out at "
                + formatCount(quote.visibleDepthTotal()) + "x";
            case PartialUnknownDepth -> "visible top-30 depth ended at "
                + formatCount(quote.visibleDepthTotal()) + "x (deeper book unknown)";
            case ExhaustedBook -> "only " + formatCount(quote.visibleDepthTotal()) + "x available";
            case Full -> "";
        };
        return Component.literal("  Shortfall: " + formatCount(quote.shortfall()) + "x (" + detail + ")")
            .withStyle(UiStyles.color(UiTokens.colors().warning()));
    }

    static List<Component> buildQuoteTooltipLines(DepthQuote quote) {
        var palette = UiTokens.colors();
        var lines = new ArrayList<Component>(3);
        lines.add(Component.literal(
            "Filled " + formatCount(quote.filledQuantity())
                + " of " + formatCount(quote.requestedQuantity())
                + " across " + quote.levelsConsumed()
                + (quote.levelsConsumed() == 1 ? " level" : " levels")
                + " (" + ChartScale.formatExactPrice(quote.bestUnitPrice())
                + " to " + ChartScale.formatExactPrice(quote.worstUnitPrice()) + " coins)")
            .withStyle(UiStyles.color(palette.textPrimary())));
        if (quote.side() == DepthQuote.Side.InstantSell && quote.feePercent() > 0.0) {
            lines.add(Component.literal(
                "Gross: " + ChartScale.formatExactPrice(quote.grossTotal().doubleValue())
                    + " coins, Fee (" + formatPercent(quote.feePercent()) + "%): -"
                    + ChartScale.formatExactPrice(quote.feeAmount().doubleValue()) + " coins")
                .withStyle(UiStyles.color(palette.textSecondary())));
        }
        if (quote.isPartial()) {
            String depthDetail = switch (quote.coverage()) {
                case PartialHiddenDepth -> "Visible top-30 depth is "
                    + formatCount(quote.visibleDepthTotal())
                    + "x (deeper orders exist on the full book).";
                case ExhaustedBook -> "Only "
                    + formatCount(quote.visibleDepthTotal())
                    + "x open on the book.";
                case PartialUnknownDepth -> "Visible top-30 depth ran out at "
                    + formatCount(quote.visibleDepthTotal()) + "x.";
                case Full -> "";
            };
            if (!depthDetail.isEmpty()) {
                lines.add(Component.literal(depthDetail).withStyle(UiStyles.color(palette.warning())));
            }
        }
        return List.copyOf(lines);
    }

    static String formatPercent(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static String formatCount(long count) {
        return String.format(Locale.US, "%,d", count);
    }

    private static String metadataSummary(NpcItemMetadata meta) {
        var parts = new ArrayList<String>();
        if (meta.tier() != null) {
            parts.add(meta.tier());
        }
        if (meta.category() != null) {
            parts.add(meta.category());
        }
        if (meta.soulbound() != null) {
            parts.add("Soulbound: " + meta.soulbound());
        }
        if (meta.museumCategory() != null) {
            parts.add("Museum: " + meta.museumCategory());
        }
        return String.join(", ", parts);
    }

    private UiKitButton presetButton(String label, int value) {
        var button = UiKitButton.toggle(label, value == this.quantity, () -> this.setQuantity(value));
        button.verticalSizing(UiSizing.fixed(18));
        this.presetChips.add(new PresetChip(value, button));
        return button;
    }

    private void syncPresetSelection() {
        for (var chip : this.presetChips) {
            chip.button().selected(!this.inputInvalid && chip.value() == this.quantity);
        }
    }

    private void setQuantity(int value) {
        int clamped = clampQuantity(value);
        boolean qtyChanged = clamped != this.quantity;
        this.quantity = clamped;
        boolean wasInvalid = this.inputInvalid;
        this.inputInvalid = false;
        this.quantityInput.invalid(false);
        this.quantityInput.value(String.valueOf(clamped));
        this.syncPresetSelection();
        if (wasInvalid) {
            this.onValidityChanged.run();
        }
        if (qtyChanged) {
            this.onQuantityChanged.accept(clamped);
        }
    }

    private void handleQuantityInput(String raw) {
        var parsed = parseQuantityInput(raw);
        if (parsed.isEmpty()) {
            boolean changed = !this.inputInvalid;
            this.inputInvalid = true;
            this.quantityInput.invalid(true);
            this.syncPresetSelection();
            if (changed) {
                this.onValidityChanged.run();
            }
            return;
        }
        boolean wasInvalid = this.inputInvalid;
        this.inputInvalid = false;
        this.quantityInput.invalid(false);
        int next = parsed.getAsInt();
        boolean qtyChanged = next != this.quantity;
        this.quantity = next;
        this.syncPresetSelection();
        if (qtyChanged) {
            this.onQuantityChanged.accept(next);
        } else if (wasInvalid) {
            this.onValidityChanged.run();
        }
    }

    private record PresetChip(int value, UiKitButton button) {}

    static OptionalInt parseQuantityInput(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return OptionalInt.empty();
        }
        String trimmed = raw.trim().replace(",", "");
        if (trimmed.isEmpty() || trimmed.charAt(0) == '+' || trimmed.charAt(0) == '-') {
            return OptionalInt.empty();
        }
        char last = Character.toLowerCase(trimmed.charAt(trimmed.length() - 1));
        boolean hasSuffix = last == 'k' || last == 'm';
        BigDecimal multiplier = switch (last) {
            case 'k' -> BigDecimal.valueOf(1_000L);
            case 'm' -> BigDecimal.valueOf(1_000_000L);
            default -> BigDecimal.ONE;
        };
        String numberPart = hasSuffix
            ? trimmed.substring(0, trimmed.length() - 1).trim()
            : trimmed;
        if (numberPart.isEmpty()) {
            return OptionalInt.empty();
        }
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(numberPart);
        } catch (NumberFormatException _) {
            return OptionalInt.empty();
        }
        BigDecimal scaled = parsed.multiply(multiplier).stripTrailingZeros();
        if (scaled.scale() > 0) {
            return OptionalInt.empty();
        }
        BigDecimal max = BigDecimal.valueOf(MAX_QUANTITY);
        if (scaled.compareTo(BigDecimal.ONE) < 0 || scaled.compareTo(max) > 0) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(scaled.intValueExact());
        } catch (ArithmeticException _) {
            return OptionalInt.empty();
        }
    }

    private static int clampQuantity(int value) {
        return Math.clamp(value, 1, MAX_QUANTITY);
    }
}
