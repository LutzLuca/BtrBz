package com.github.lutzluca.btrbz.core.runtime;

import com.github.lutzluca.btrbz.cache.CacheToken;
import com.github.lutzluca.btrbz.core.config.ProfileConfig;
import com.github.lutzluca.btrbz.utils.Utils;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import org.jetbrains.annotations.Nullable;

/** Client-thread profile identity, Ironman mode detection, and bounded verification on SkyBlock. */
@Slf4j
public final class ProfileTracker {
    private static final int AUTOMATIC_MESSAGE_TICKS = 200;
    private static final int RESPONSE_TICKS = 100;
    private static final String PROFILE_ID_PREFIX = "Profile ID: ";
    private static final String TAB_PROFILE_PREFIX = "Profile: ";
    private static final char IRONMAN_SYMBOL = '\u2672';

    private final BooleanSupplier enabled;
    private final BiConsumer<Integer, Runnable> schedule;
    private final BooleanSupplier requestProfileId;
    private final Runnable resetSession;
    private final Consumer<Notice> notifyPlayer;
    private final Supplier<List<String>> tabListLines;
    private final Supplier<List<String>> scoreboardLines;
    private final Supplier<ProfileMode.Preference> modePreference;
    private final Consumer<ProfileMode> onModeChanged;
    private final BiConsumer<ProfileConfig.Scope, Optional<String>> onScopeChanged;

    @Getter
    @Accessors(fluent = true)
    private final CacheToken modeChanges = CacheToken.named("profile.mode");

    private Optional<String> server = Optional.empty();
    private Optional<UUID> profileId = Optional.empty();
    private Verification verification = Verification.Inactive;
    private long verificationGeneration;
    private @Nullable ProfileMode detectedMode;
    private @Nullable String detectedProfileName;
    private ModeEvidence detectedEvidence = ModeEvidence.None;
    private long detectedGeneration = -1L;
    private ProfileMode effectiveMode;
    private ProfileConfig.Scope publishedScope = ProfileConfig.Scope.OutsideSkyBlock.INSTANCE;
    private @Nullable String publishedProfileName;

    public ProfileTracker(
        BooleanSupplier enabled,
        BiConsumer<Integer, Runnable> schedule,
        BooleanSupplier requestProfileId,
        Runnable resetSession,
        Consumer<Notice> notifyPlayer
    ) {
        this(
            enabled,
            schedule,
            requestProfileId,
            resetSession,
            notifyPlayer,
            List::of,
            List::of,
            () -> ProfileMode.Preference.Auto,
            _ -> {});
    }

    public ProfileTracker(
        BooleanSupplier enabled,
        BiConsumer<Integer, Runnable> schedule,
        BooleanSupplier requestProfileId,
        Runnable resetSession,
        Consumer<Notice> notifyPlayer,
        Supplier<List<String>> tabListLines,
        Supplier<List<String>> scoreboardLines,
        Supplier<ProfileMode.Preference> modePreference,
        Consumer<ProfileMode> onModeChanged
    ) {
        this(
            enabled,
            schedule,
            requestProfileId,
            resetSession,
            notifyPlayer,
            tabListLines,
            scoreboardLines,
            modePreference,
            onModeChanged,
            (_, _) -> {});
    }

    public ProfileTracker(
        BooleanSupplier enabled,
        BiConsumer<Integer, Runnable> schedule,
        BooleanSupplier requestProfileId,
        Runnable resetSession,
        Consumer<Notice> notifyPlayer,
        Supplier<List<String>> tabListLines,
        Supplier<List<String>> scoreboardLines,
        Supplier<ProfileMode.Preference> modePreference,
        Consumer<ProfileMode> onModeChanged,
        BiConsumer<ProfileConfig.Scope, Optional<String>> onScopeChanged
    ) {
        this.enabled = Objects.requireNonNull(enabled, "enabled");
        this.schedule = Objects.requireNonNull(schedule, "schedule");
        this.requestProfileId = Objects.requireNonNull(requestProfileId, "requestProfileId");
        this.resetSession = Objects.requireNonNull(resetSession, "resetSession");
        this.notifyPlayer = Objects.requireNonNull(notifyPlayer, "notifyPlayer");
        this.tabListLines = Objects.requireNonNull(tabListLines, "tabListLines");
        this.scoreboardLines = Objects.requireNonNull(scoreboardLines, "scoreboardLines");
        this.modePreference = Objects.requireNonNull(modePreference, "modePreference");
        this.onModeChanged = Objects.requireNonNull(onModeChanged, "onModeChanged");
        this.onScopeChanged = Objects.requireNonNull(onScopeChanged, "onScopeChanged");
        this.effectiveMode = this.resolvePreference().resolve(null);
    }

    public void register() {
        // Fabric calls every ALLOW_GAME listener, including when another listener hides the message.
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (!overlay) {
                this.onMessage(Utils.stripFormattingCodes(message.getString()));
            }
            return true;
        });
    }

    public void onLocation(Optional<String> skyBlockServer) {
        boolean changed = !this.server.equals(skyBlockServer);
        this.server = skyBlockServer;
        if (this.server.isEmpty()) {
            this.clearIdentity(Verification.Inactive);
        } else if (!this.enabled.getAsBoolean()) {
            if (changed || this.verification != Verification.Verified) {
                this.clearIdentity(Verification.Disabled);
            } else {
                // Same server while already verified: cancel any pending callbacks without dropping identity.
                this.verificationGeneration++;
            }
        } else if (changed || this.verification != Verification.Verified) {
            this.beginVerification();
        } else {
            this.pollProfileMode();
        }
    }

    /** Follow the existing global enable setting without tying identity to market availability. */
    public void refreshEnabled() {
        this.onLocation(this.server);
    }

    public void onMessage(String message) {
        if (this.server.isEmpty()) {
            return;
        }
        if (!message.startsWith(PROFILE_ID_PREFIX)) {
            return;
        }
        String value = message.substring(PROFILE_ID_PREFIX.length());
        UUID next;
        try {
            next = UUID.fromString(value);
        } catch (IllegalArgumentException _) {
            return;
        }
        if (!next.toString().equalsIgnoreCase(value)) {
            return;
        }

        var previous = this.profileId;
        boolean incomingEvidenceCollected = this.detectedGeneration == this.verificationGeneration
            && this.detectedEvidence != ModeEvidence.None
            && (this.verification == Verification.WaitingForMessage
                || this.verification == Verification.WaitingForReply);
        this.profileId = Optional.of(next);
        this.verification = Verification.Verified;
        this.verificationGeneration++;
        log.debug("SkyBlock profile verified: profileId={}, server={}", next, this.server.orElseThrow());
        if (previous.isPresent() && !previous.get().equals(next)) {
            log.info("SkyBlock profile changed: previous={}, current={}", previous.get(), next);
            if (!incomingEvidenceCollected) {
                this.clearDetectedMode();
            }
            this.refreshDetectedNameFromTabList();
            this.publishScope();
            if (this.enabled.getAsBoolean()) {
                this.resetSession.run();
                this.notifyPlayer.accept(new Notice("SkyBlock profile changed. Session state reset.", false));
            }
        } else {
            this.refreshDetectedNameFromTabList();
            this.publishScope();
        }
        this.pollProfileMode();
    }

    private void refreshDetectedNameFromTabList() {
        List<String> tabLines = this.tabListLines.get();
        if (tabLines != null && !tabLines.isEmpty()) {
            detectNameFromTabList(tabLines).ifPresent(name -> this.detectedProfileName = name);
        }
    }

    /**
     * Polls Hypixel's Tab List Profile widget (authoritative, e.g. {@code Profile: Papaya ♲})
     * with a positive-only scoreboard fallback for Ironman markers while in confirmed SkyBlock.
     */
    public void pollProfileMode() {
        if (this.server.isEmpty()) {
            return;
        }
        List<String> tabLines = this.tabListLines.get();
        if (tabLines != null && !tabLines.isEmpty()) {
            var nameFromTab = detectNameFromTabList(tabLines);
            if (nameFromTab.isPresent() && !nameFromTab.get().equals(this.detectedProfileName)) {
                this.detectedProfileName = nameFromTab.get();
                this.publishScope();
            }
            if (!this.enabled.getAsBoolean()) {
                return;
            }
            var fromTab = detectModeFromTabList(tabLines);
            if (fromTab.isPresent()) {
                var candidate = fromTab.get();
                if (this.detectedMode != candidate || this.detectedEvidence != ModeEvidence.TabList) {
                    this.detectedMode = candidate;
                    this.detectedEvidence = ModeEvidence.TabList;
                    this.detectedGeneration = this.verificationGeneration;
                    this.recomputeEffectiveMode("tab list profile mode detected");
                }
                return;
            }
        }

        if (!this.enabled.getAsBoolean()) {
            return;
        }

        // Scoreboard fallback only affirms Ironman; ordinary scoreboard lines never downgrade Ironman.
        if (this.detectedEvidence == ModeEvidence.TabList) {
            return;
        }
        List<String> sbLines = this.scoreboardLines.get();
        if (sbLines == null || sbLines.isEmpty()) {
            return;
        }
        var fromScoreboard = detectIronmanFromScoreboard(sbLines);
        if (fromScoreboard.isPresent() && this.detectedMode != ProfileMode.Ironman) {
            this.detectedMode = ProfileMode.Ironman;
            this.detectedEvidence = ModeEvidence.Scoreboard;
            this.detectedGeneration = this.verificationGeneration;
            this.recomputeEffectiveMode("scoreboard profile mode detected");
        }
    }

    public ProfileMode effectiveMode() {
        return this.effectiveMode;
    }

    public Optional<ProfileMode> detectedMode() {
        return Optional.ofNullable(this.detectedMode);
    }

    public Optional<String> detectedProfileName() {
        return Optional.ofNullable(this.detectedProfileName);
    }

    public Optional<UUID> verifiedProfileId() {
        return this.verification == Verification.Verified ? this.profileId : Optional.empty();
    }

    public ProfileConfig.Scope activeScope() {
        return switch (this.verification) {
            case Inactive -> ProfileConfig.Scope.OutsideSkyBlock.INSTANCE;
            case Disabled -> this.server.isPresent()
                ? ProfileConfig.Scope.Unverified.INSTANCE
                : ProfileConfig.Scope.OutsideSkyBlock.INSTANCE;
            case WaitingForMessage, WaitingForReply, Failed -> ProfileConfig.Scope.Unverified.INSTANCE;
            case Verified -> this.profileId.<ProfileConfig.Scope>map(ProfileConfig.Scope.Verified::new)
                .orElse(ProfileConfig.Scope.Unverified.INSTANCE);
        };
    }

    public ProfileMode.Preference preference() {
        return this.resolvePreference();
    }

    public void refreshModePreference() {
        this.recomputeEffectiveMode("profile mode preference changed");
    }

    public void forceReset() {
        boolean recheck = this.server.isPresent() && this.enabled.getAsBoolean();
        this.clearIdentity(recheck
            ? Verification.WaitingForReply
            : this.server.isPresent() ? Verification.Disabled : Verification.Inactive);
        log.info("Forced session reset: server={}", this.server.orElse("unknown"));
        this.resetSession.run();
        this.notifyPlayer.accept(new Notice(recheck
            ? "Session state reset. Rechecking your SkyBlock profile."
            : this.server.isPresent()
                ? "Session state reset. Run /profileid to confirm your SkyBlock profile while BtrBz is disabled."
                : "Session state reset. Profile verification is currently inactive.",
            false));
        if (recheck) {
            this.pollProfileMode();
            this.sendRequest(this.verificationGeneration);
        }
    }

    public Status status() {
        return new Status(
            this.profileId,
            this.verification,
            this.effectiveMode,
            Optional.ofNullable(this.detectedMode),
            this.resolvePreference());
    }

    static Optional<String> detectNameFromTabList(List<String> lines) {
        for (String raw : lines) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String line = Utils.cleanDisplayName(raw);
            if (!line.startsWith(TAB_PROFILE_PREFIX)) {
                continue;
            }
            String rest = line.substring(TAB_PROFILE_PREFIX.length()).trim();
            if (rest.isEmpty()) {
                continue;
            }
            int symbolIdx = rest.indexOf(IRONMAN_SYMBOL);
            String candidate = symbolIdx >= 0 ? rest.substring(0, symbolIdx).trim() : rest;
            int spaceIdx = candidate.indexOf(' ');
            String name = spaceIdx >= 0 ? candidate.substring(0, spaceIdx).trim() : candidate;
            if (!name.isEmpty()) {
                return Optional.of(name);
            }
        }
        return Optional.empty();
    }

    /**
     * Parses Hypixel's Tab List Profile widget entry:
     * {@code Profile: Papaya ♲} -> Ironman, {@code Profile: Mango} -> Normal.
     */
    static Optional<ProfileMode> detectModeFromTabList(List<String> lines) {
        for (String raw : lines) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String line = Utils.cleanDisplayName(raw);
            if (!line.startsWith(TAB_PROFILE_PREFIX)) {
                continue;
            }
            String rest = line.substring(TAB_PROFILE_PREFIX.length()).trim();
            if (rest.isEmpty()) {
                continue;
            }
            if (rest.indexOf(IRONMAN_SYMBOL) >= 0) {
                return Optional.of(ProfileMode.Ironman);
            }
            return Optional.of(ProfileMode.Normal);
        }
        return Optional.empty();
    }

    static Optional<ProfileMode> detectIronmanFromScoreboard(List<String> lines) {
        for (String raw : lines) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String line = Utils.cleanDisplayName(raw);
            if (line.indexOf(IRONMAN_SYMBOL) >= 0 || line.contains("Ironman")) {
                return Optional.of(ProfileMode.Ironman);
            }
        }
        return Optional.empty();
    }

    private void clearIdentity(Verification next) {
        this.verificationGeneration++;
        this.profileId = Optional.empty();
        this.verification = next;
        this.clearDetectedMode();
        this.publishScope();
    }

    private void clearDetectedMode() {
        this.detectedMode = null;
        this.detectedProfileName = null;
        this.detectedEvidence = ModeEvidence.None;
        this.detectedGeneration = -1L;
        this.recomputeEffectiveMode("detected profile mode cleared");
    }

    private void publishScope() {
        var nextScope = this.activeScope();
        String nextName = nextScope instanceof ProfileConfig.Scope.Verified ? this.detectedProfileName : null;
        if (nextScope.equals(this.publishedScope) && Objects.equals(nextName, this.publishedProfileName)) {
            return;
        }
        this.publishedScope = nextScope;
        this.publishedProfileName = nextName;
        try {
            this.onScopeChanged.accept(nextScope, Optional.ofNullable(nextName));
        } catch (RuntimeException err) {
            log.error("Profile scope change listener failed for scope {}", nextScope, err);
        }
    }

    private ProfileMode.Preference resolvePreference() {
        var pref = this.modePreference.get();
        return pref != null ? pref : ProfileMode.Preference.Auto;
    }

    private void recomputeEffectiveMode(String reason) {
        var pref = this.resolvePreference();
        var next = pref.resolve(this.detectedMode);
        if (this.effectiveMode == next) {
            return;
        }
        this.effectiveMode = next;
        this.modeChanges.invalidate(reason);
        if (pref == ProfileMode.Preference.Auto && next.isRestricted() && this.server.isPresent()) {
            this.notifyPlayer.accept(new Notice(
                "Detected Ironman profile. Unavailable Bazaar features were hidden (Booster Cookies stay active).",
                Notice.Action.SwitchToNormal));
        }
        try {
            this.onModeChanged.accept(next);
        } catch (RuntimeException err) {
            log.error("Profile mode change listener failed for mode {}", next, err);
        }
    }

    private void beginVerification() {
        long generation = ++this.verificationGeneration;
        this.verification = Verification.WaitingForMessage;
        this.publishScope();
        this.schedule.accept(AUTOMATIC_MESSAGE_TICKS, () -> this.sendRequest(generation));
    }

    private boolean isCurrent(long generation) {
        return generation == this.verificationGeneration
            && this.server.isPresent()
            && this.enabled.getAsBoolean();
    }

    private void sendRequest(long generation) {
        if (!this.isCurrent(generation)) {
            return;
        }
        boolean sent = false;
        try {
            sent = this.requestProfileId.getAsBoolean();
        } catch (RuntimeException error) {
            log.warn("Failed to request SkyBlock profile ID", error);
        }
        if (!sent) {
            this.verificationFailed(generation);
            return;
        }
        this.verification = Verification.WaitingForReply;
        log.debug("Requested SkyBlock profile ID: server={}", this.server.orElseThrow());
        this.schedule.accept(RESPONSE_TICKS, () -> this.verificationFailed(generation));
    }

    private void verificationFailed(long generation) {
        if (!this.isCurrent(generation)) {
            return;
        }
        this.verification = Verification.Failed;
        this.publishScope();
        log.warn("SkyBlock profile verification failed: server={}, lastKnownId={}",
            this.server.orElseThrow(), this.profileId);
        this.notifyPlayer.accept(new Notice(
            "Could not verify your SkyBlock profile. Existing state was kept.", true));
    }

    public enum Verification {
        Inactive,
        Disabled,
        WaitingForMessage,
        WaitingForReply,
        Verified,
        Failed
    }

    public record Status(
        Optional<UUID> lastKnownId,
        Verification verification,
        ProfileMode effectiveMode,
        Optional<ProfileMode> detectedMode,
        ProfileMode.Preference preference
    ) {
        public String description() {
            String identity = "Last known profile: " + this.lastKnownId.map(UUID::toString).orElse("unknown") + ". ";
            String modeDetail = this.preference == ProfileMode.Preference.Auto
                ? "Mode: " + this.effectiveMode.label()
                    + (this.detectedMode.isPresent() ? " (auto-detected). " : " (auto default). ")
                : "Mode: " + this.effectiveMode.label() + " (manual override). ";
            return identity + modeDetail + switch (this.verification) {
                case Inactive -> "Tracking inactive outside confirmed SkyBlock.";
                case Disabled -> "Passive tracking while BtrBz is disabled. Run /profileid to confirm manually.";
                case WaitingForMessage -> "Awaiting automatic profile confirmation.";
                case WaitingForReply -> "Awaiting /profileid reply.";
                case Verified -> "Verified on the current server.";
                case Failed -> "Verification failed. Use /btrbz profile reset if needed.";
            };
        }
    }

    private enum ModeEvidence {
        None,
        Scoreboard,
        TabList
    }

    public record Notice(String message, Action action) {
        public Notice(String message, boolean offerReset) {
            this(message, offerReset ? Action.OfferReset : Action.None);
        }

        public boolean offerReset() {
            return this.action == Action.OfferReset;
        }

        public enum Action {
            None,
            OfferReset,
            SwitchToNormal
        }
    }
}
