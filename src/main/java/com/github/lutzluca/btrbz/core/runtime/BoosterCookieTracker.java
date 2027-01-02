package com.github.lutzluca.btrbz.core.runtime;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Client-thread Booster Cookie buff detection from Hypixel tab footer, tab widget, and chat. */
@Slf4j
public final class BoosterCookieTracker {

    private static final String FOOTER_HEADER = "Cookie Buff";
    private static final String WIDGET_PREFIX = "Cookie Buff: ";
    private static final String CHAT_CONSUMED_PREFIX = "You consumed a Booster Cookie!";
    private static final String CHAT_REQUIRED_PREFIX = "You need the Cookie Buff";
    private static final String INACTIVE_NOT_ACTIVE = "Not active";
    private static final String INACTIVE_NOT_ACTIVE_BANG = "Not active!";

    private static final Set<String> TIME_UNITS = Set.of(
        "y", "yr", "yrs", "year", "years",
        "mo", "mon", "mons", "month", "months",
        "w", "wk", "wks", "week", "weeks",
        "d", "day", "days",
        "h", "hr", "hrs", "hour", "hours",
        "m", "min", "mins", "minute", "minutes",
        "s", "sec", "secs", "second", "seconds");

    private final BooleanSupplier enabled;
    private final Supplier<List<String>> tabListLines;
    private final Consumer<State> onStateChanged;
    private final Consumer<Runnable> clientExecutor;
    private final AtomicBoolean disconnectResetPending = new AtomicBoolean(false);

    @Getter
    @Accessors(fluent = true)
    private final CacheToken changes = CacheToken.named("profile.booster-cookie");

    private Optional<String> server = Optional.empty();
    private boolean awaitingLocationAfterJoin;
    private @Nullable String pendingFooterText;
    private @Nullable String currentServerFooterText;
    private State state = State.Unknown;
    private Evidence evidence = Evidence.None;
    private @Nullable String durationText;
    private @Nullable String lastWidgetValue;
    private @Nullable String suppressedWidgetValue;
    private @Nullable String lastFooterValue;
    private @Nullable String suppressedFooterValue;

    public BoosterCookieTracker(BooleanSupplier enabled, Supplier<List<String>> tabListLines) {
        this(enabled, tabListLines, _ -> {});
    }

    public BoosterCookieTracker(
        BooleanSupplier enabled,
        Supplier<List<String>> tabListLines,
        Consumer<State> onStateChanged
    ) {
        this(enabled, tabListLines, onStateChanged, task -> Minecraft.getInstance().execute(task));
    }

    BoosterCookieTracker(
        BooleanSupplier enabled,
        Supplier<List<String>> tabListLines,
        Consumer<State> onStateChanged,
        Consumer<Runnable> clientExecutor
    ) {
        this.enabled = Objects.requireNonNull(enabled, "enabled");
        this.tabListLines = Objects.requireNonNull(tabListLines, "tabListLines");
        this.onStateChanged = Objects.requireNonNull(onStateChanged, "onStateChanged");
        this.clientExecutor = Objects.requireNonNull(clientExecutor, "clientExecutor");
    }

    public void register() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> this.onPlayJoin());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> this.onDisconnectEvent());
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (!overlay) {
                this.onMessage(Utils.stripFormattingCodes(message.getString()));
            }
            return true;
        });
    }

    void onDisconnectEvent() {
        this.disconnectResetPending.set(true);
        this.clientExecutor.accept(this::drainPendingDisconnect);
    }

    public void drainPendingDisconnect() {
        if (!this.disconnectResetPending.get()) {
            return;
        }
        if (this.disconnectResetPending.compareAndSet(true, false)) {
            this.onDisconnect();
        }
    }

    public void onPlayJoin() {
        this.drainPendingDisconnect();
        this.awaitingLocationAfterJoin = true;
        this.pendingFooterText = null;
        this.currentServerFooterText = null;
        this.reset("joined server");
    }

    public void onDisconnect() {
        this.disconnectResetPending.set(false);
        this.awaitingLocationAfterJoin = false;
        this.pendingFooterText = null;
        this.currentServerFooterText = null;
        this.server = Optional.empty();
        this.reset("disconnected");
    }

    public void onLocation(Optional<String> skyBlockServer) {
        this.drainPendingDisconnect();
        Objects.requireNonNull(skyBlockServer, "skyBlockServer");
        boolean changed = !this.server.equals(skyBlockServer);
        boolean wasAwaitingJoin = this.awaitingLocationAfterJoin;
        this.awaitingLocationAfterJoin = false;
        this.server = skyBlockServer;

        String pending = this.pendingFooterText;
        this.pendingFooterText = null;

        if (this.server.isEmpty()) {
            this.currentServerFooterText = null;
            this.reset("left skyblock");
            return;
        }
        if (changed || wasAwaitingJoin) {
            this.currentServerFooterText = pending;
        }
        if (!this.enabled.getAsBoolean()) {
            this.reset("mod disabled");
            return;
        }
        if (changed || wasAwaitingJoin) {
            this.reset("skyblock location changed");
            if (pending != null) {
                this.applyFooterText(pending);
            }
        }
    }

    public void refreshEnabled() {
        this.drainPendingDisconnect();
        if (!this.enabled.getAsBoolean()) {
            this.reset("mod disabled");
            return;
        }
        if (this.isTracking() && this.state == State.Unknown && this.currentServerFooterText != null) {
            this.applyFooterText(this.currentServerFooterText);
        }
    }

    public void onTabFooter(@Nullable Component footer) {
        this.onTabFooterText(footer == null ? null : footer.getString());
    }

    public void onTabFooterText(@Nullable String footerText) {
        this.drainPendingDisconnect();
        String normalized = footerText == null || footerText.isBlank() ? null : footerText;
        if (this.awaitingLocationAfterJoin || this.server.isEmpty()) {
            this.pendingFooterText = normalized;
            return;
        }
        this.currentServerFooterText = normalized;
        if (!this.isTracking() || normalized == null) {
            return;
        }
        this.applyFooterText(normalized);
    }

    private void applyFooterText(String footerText) {
        var extracted = extractFooterCookieLine(footerText);
        if (extracted.isEmpty()) {
            return;
        }
        String rawValue = extracted.get();
        this.lastFooterValue = rawValue;
        if (rawValue.equals(this.suppressedFooterValue)) {
            return;
        }
        var parsed = parseCookieValue(rawValue);
        if (parsed.isEmpty()) {
            return;
        }
        this.suppressedFooterValue = null;
        this.suppressOppositeCurrentWidget(parsed.get().state());
        this.applyObservedState(parsed.get(), Evidence.TabFooter, "tab footer cookie buff updated");
    }

    public void pollTabWidget() {
        this.drainPendingDisconnect();
        if (!this.isTracking()) {
            return;
        }
        List<String> lines = this.tabListLines.get();
        if (lines == null || lines.isEmpty()) {
            return;
        }
        var extracted = extractWidgetCookieLine(lines);
        if (extracted.isEmpty()) {
            return;
        }
        String rawValue = extracted.get();
        boolean firstWidgetObservation = this.lastWidgetValue == null;
        this.lastWidgetValue = rawValue;
        if (rawValue.equals(this.suppressedWidgetValue)) {
            return;
        }
        var parsed = parseCookieValue(rawValue);
        if (parsed.isEmpty()) {
            return;
        }
        if (firstWidgetObservation
            && this.state != State.Unknown
            && parsed.get().state() != this.state) {
            this.suppressedWidgetValue = rawValue;
            return;
        }
        this.suppressedWidgetValue = null;
        this.applyObservedState(parsed.get(), Evidence.TabWidget, "tab widget cookie buff updated");
    }

    public void onMessage(String message) {
        this.drainPendingDisconnect();
        if (!this.isTracking() || message == null || message.isBlank()) {
            return;
        }
        String cleaned = Utils.cleanDisplayName(message);
        if (isCookieConsumedMessage(cleaned)) {
            this.suppressOppositeCurrentWidget(State.Active);
            this.suppressedFooterValue = this.lastFooterValue;
            this.applyObservedState(
                new ParsedCookie(State.Active, null),
                Evidence.ChatConsumed,
                "booster cookie consumed chat message");
            return;
        }
        if (isCookieRequiredMessage(cleaned)) {
            this.suppressOppositeCurrentWidget(State.Inactive);
            this.suppressedFooterValue = this.lastFooterValue;
            this.applyObservedState(
                new ParsedCookie(State.Inactive, null),
                Evidence.ChatRequired,
                "booster cookie required chat message");
        }
    }

    private void suppressOppositeCurrentWidget(State authoritativeState) {
        String widgetValue = this.lastWidgetValue;
        if (widgetValue == null) {
            List<String> lines = this.tabListLines.get();
            if (lines != null && !lines.isEmpty()) {
                widgetValue = extractWidgetCookieLine(lines).orElse(null);
                if (widgetValue != null) {
                    this.lastWidgetValue = widgetValue;
                }
            }
        }
        if (widgetValue != null) {
            var widgetParsed = parseCookieValue(widgetValue);
            if (widgetParsed.isPresent() && widgetParsed.get().state() != authoritativeState) {
                this.suppressedWidgetValue = widgetValue;
            }
        }
    }

    public State state() {
        return this.state;
    }

    /** Fails open when Unknown so remote commands stay usable until confirmed Inactive. */
    public boolean allowsRemoteAccess() {
        return this.state != State.Inactive;
    }

    public Status status() {
        return new Status(this.state, this.evidence, Optional.ofNullable(this.durationText));
    }

    static Optional<String> extractFooterCookieLine(String footerText) {
        boolean expectValue = false;
        for (String rawLine : footerText.lines().toList()) {
            String cleaned = Utils.cleanDisplayName(rawLine);
            if (expectValue) {
                return cleaned.isEmpty() ? Optional.empty() : Optional.of(cleaned);
            }
            if (FOOTER_HEADER.equals(cleaned)) {
                expectValue = true;
            }
        }
        return Optional.empty();
    }

    static Optional<String> extractWidgetCookieLine(List<String> lines) {
        for (String rawLine : lines) {
            if (rawLine == null || rawLine.isBlank()) {
                continue;
            }
            String cleaned = Utils.cleanDisplayName(rawLine);
            if (!cleaned.startsWith(WIDGET_PREFIX)) {
                continue;
            }
            String value = cleaned.substring(WIDGET_PREFIX.length()).trim();
            if (!value.isEmpty()) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    static Optional<ParsedCookie> parseCookieValue(String rawValue) {
        if (rawValue == null) {
            return Optional.empty();
        }
        String value = Utils.cleanDisplayName(rawValue);
        if (value.isEmpty()) {
            return Optional.empty();
        }
        if (isConfirmedInactive(value)) {
            return Optional.of(new ParsedCookie(State.Inactive, null));
        }
        if (isPositiveDuration(value)) {
            return Optional.of(new ParsedCookie(State.Active, value));
        }
        return Optional.empty();
    }

    static boolean isCookieConsumedMessage(String cleaned) {
        return cleaned.equals(CHAT_CONSUMED_PREFIX)
            || cleaned.startsWith(CHAT_CONSUMED_PREFIX + " ");
    }

    static boolean isCookieRequiredMessage(String cleaned) {
        if (!cleaned.startsWith(CHAT_REQUIRED_PREFIX)) {
            return false;
        }
        if (cleaned.length() == CHAT_REQUIRED_PREFIX.length()) {
            return true;
        }
        char boundary = cleaned.charAt(CHAT_REQUIRED_PREFIX.length());
        return !Character.isLetterOrDigit(boundary);
    }

    private static boolean isConfirmedInactive(String value) {
        if (value.equalsIgnoreCase(INACTIVE_NOT_ACTIVE) || value.equalsIgnoreCase(INACTIVE_NOT_ACTIVE_BANG)) {
            return true;
        }
        if (value.length() > INACTIVE_NOT_ACTIVE_BANG.length()
            && value.regionMatches(true, 0, INACTIVE_NOT_ACTIVE_BANG, 0, INACTIVE_NOT_ACTIVE_BANG.length())
            && !Character.isLetterOrDigit(value.charAt(INACTIVE_NOT_ACTIVE_BANG.length()))) {
            return true;
        }
        return value.length() > INACTIVE_NOT_ACTIVE.length()
            && value.regionMatches(true, 0, INACTIVE_NOT_ACTIVE, 0, INACTIVE_NOT_ACTIVE.length())
            && !Character.isLetterOrDigit(value.charAt(INACTIVE_NOT_ACTIVE.length()));
    }

    static boolean isPositiveDuration(String value) {
        List<String> tokens = splitDurationTokens(value);
        if (tokens.isEmpty()) {
            return false;
        }
        boolean foundPositive = false;
        int index = 0;
        while (index < tokens.size()) {
            String token = tokens.get(index);
            int digitEnd = scanDigits(token);
            if (digitEnd == 0) {
                return false;
            }
            long amount = parsePositiveOrZero(token, 0, digitEnd);
            if (amount < 0) {
                return false;
            }
            String unit;
            if (digitEnd < token.length()) {
                unit = token.substring(digitEnd).toLowerCase(Locale.ROOT);
                index++;
            } else {
                if (index + 1 >= tokens.size()) {
                    return false;
                }
                unit = tokens.get(index + 1).toLowerCase(Locale.ROOT);
                index += 2;
            }
            if (!TIME_UNITS.contains(unit)) {
                return false;
            }
            if (amount > 0) {
                foundPositive = true;
            }
        }
        return foundPositive;
    }

    private static List<String> splitDurationTokens(String value) {
        var tokens = new ArrayList<String>();
        int start = -1;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            boolean separator = Character.isWhitespace(ch) || ch == ',';
            if (separator) {
                if (start >= 0) {
                    tokens.add(value.substring(start, i));
                    start = -1;
                }
            } else if (start < 0) {
                start = i;
            }
        }
        if (start >= 0) {
            tokens.add(value.substring(start));
        }
        return tokens;
    }

    private static int scanDigits(String token) {
        int i = 0;
        while (i < token.length() && Character.isDigit(token.charAt(i))) {
            i++;
        }
        return i;
    }

    private static long parsePositiveOrZero(String token, int start, int end) {
        long value = 0;
        for (int i = start; i < end; i++) {
            int digit = token.charAt(i) - '0';
            if (value > (Long.MAX_VALUE - digit) / 10L) {
                return -1;
            }
            value = value * 10L + digit;
        }
        return value;
    }

    private boolean isTracking() {
        return !this.awaitingLocationAfterJoin && this.server.isPresent() && this.enabled.getAsBoolean();
    }

    private void applyObservedState(ParsedCookie parsed, Evidence source, String reason) {
        State previousState = this.state;
        boolean stateChanged = previousState != parsed.state();
        boolean metadataChanged = this.evidence != source
            || !Objects.equals(this.durationText, parsed.durationText());
        this.state = parsed.state();
        this.evidence = source;
        this.durationText = parsed.durationText();
        if (!stateChanged && !metadataChanged) {
            return;
        }
        if (stateChanged) {
            log.debug("Booster Cookie state changed: previous={}, current={}, evidence={}, duration={}",
                previousState, this.state, this.evidence, this.durationText);
            this.changes.invalidate(reason);
            try {
                this.onStateChanged.accept(this.state);
            } catch (RuntimeException err) {
                log.error("Booster Cookie state listener failed for state {}", this.state, err);
            }
        }
    }

    private void reset(String reason) {
        this.lastWidgetValue = null;
        this.suppressedWidgetValue = null;
        this.lastFooterValue = null;
        this.suppressedFooterValue = null;
        boolean stateChanged = this.state != State.Unknown;
        this.state = State.Unknown;
        this.evidence = Evidence.None;
        this.durationText = null;
        if (stateChanged) {
            this.changes.invalidate(reason);
            try {
                this.onStateChanged.accept(State.Unknown);
            } catch (RuntimeException err) {
                log.error("Booster Cookie reset listener failed", err);
            }
        }
    }

    public enum State {
        Unknown("Unknown"),
        Active("Active"),
        Inactive("Inactive");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return this.label;
        }
    }

    public enum Evidence {
        None,
        TabFooter,
        TabWidget,
        ChatConsumed,
        ChatRequired
    }

    public record Status(State state, Evidence evidence, Optional<String> durationText) {
        public String description() {
            return switch (this.state) {
                case Active -> this.durationText
                    .map(duration -> "Cookie Buff: Active (" + duration + ").")
                    .orElse("Cookie Buff: Active.");
                case Inactive -> "Cookie Buff: Inactive (remote /bz shortcuts disabled).";
                case Unknown -> "Cookie Buff: Unknown.";
            };
        }
    }

    record ParsedCookie(State state, @Nullable String durationText) {}
}
