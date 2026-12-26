package com.github.lutzluca.btrbz.core.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ProfileTrackerTest {
    private static final UUID MANGO = UUID.fromString("57ae3cb0-fa01-4eb2-bc51-34529412d3bb");
    private static final UUID PEAR = UUID.fromString("0f053cff-1f1f-4f6c-ad16-b1a486bb84de");

    private final PriorityQueue<Scheduled> tasks = new PriorityQueue<>(Comparator.comparingLong(Scheduled::tick));
    private final List<ProfileTracker.Notice> notices = new ArrayList<>();
    private final List<Optional<UUID>> identitiesAtReset = new ArrayList<>();
    private boolean enabled = true;
    private boolean canSend = true;
    private int requests;
    private long tick;
    private final ProfileTracker tracker = new ProfileTracker(() -> this.enabled,
        (delay, task) -> this.tasks.add(new Scheduled(this.tick + delay, task)),
        () -> {
            this.requests++;
            return this.canSend;
        }, this::recordReset, this.notices::add);

    @Test
    void uuidChangesResetOnceWhileDuplicatesTransfersAndFreshBaselinesDoNot() {
        this.tracker.onLocation(Optional.of("miniA"));
        this.tracker.onMessage("ProfileId: " + MANGO);
        this.tracker.onMessage("Profile ID: 1-1-1-1-1");
        Assertions.assertTrue(this.tracker.status().lastKnownId().isEmpty());
        this.tracker.onMessage("Profile ID: " + MANGO);
        this.advance(200);
        Assertions.assertEquals(0, this.requests);

        this.tracker.onLocation(Optional.of("miniB"));
        this.tracker.onMessage("Profile ID: " + MANGO);
        this.tracker.onMessage("Profile ID: " + PEAR);
        this.tracker.onMessage("Profile ID: " + PEAR);
        this.advance(300);

        Assertions.assertEquals(List.of(Optional.of(PEAR)), this.identitiesAtReset);
        Assertions.assertEquals(0, this.requests);
        Assertions.assertEquals(ProfileTracker.Verification.Verified, this.tracker.status().verification());

        this.tracker.onLocation(Optional.empty());
        this.tracker.onLocation(Optional.of("miniC"));
        this.tracker.onMessage("Profile ID: " + MANGO);
        Assertions.assertEquals(1, this.identitiesAtReset.size());
    }

    @Test
    void fallbackRunsOnceAndFailureKeepsIdentityUntilAValidMessageArrives() {
        this.tracker.onLocation(Optional.of("miniA"));
        this.tracker.onMessage("Profile ID: " + MANGO);
        this.tracker.onLocation(Optional.of("miniB"));
        this.advance(199);
        Assertions.assertEquals(0, this.requests);
        this.advance(1);
        Assertions.assertEquals(1, this.requests);
        Assertions.assertEquals(ProfileTracker.Verification.WaitingForReply, this.tracker.status().verification());
        this.advance(99);
        Assertions.assertTrue(this.notices.isEmpty());
        this.advance(1);

        Assertions.assertEquals(ProfileTracker.Verification.Failed, this.tracker.status().verification());
        Assertions.assertEquals(Optional.of(MANGO), this.tracker.status().lastKnownId());
        Assertions.assertTrue(this.identitiesAtReset.isEmpty());
        Assertions.assertEquals(1, this.notices.size());
        Assertions.assertTrue(this.notices.getFirst().offerReset());
        this.advance(1000);
        Assertions.assertEquals(1, this.requests);
        Assertions.assertEquals(1, this.notices.size());

        this.tracker.onMessage("Profile ID: " + PEAR);
        Assertions.assertEquals(List.of(Optional.of(PEAR)), this.identitiesAtReset);
        Assertions.assertEquals(ProfileTracker.Verification.Verified, this.tracker.status().verification());
    }

    @Test
    void supersededDisconnectedAndDisabledAttemptsCannotSendOrWarn() {
        this.tracker.onLocation(Optional.of("miniA"));
        this.advance(100);
        this.tracker.onLocation(Optional.of("miniB"));
        this.advance(100);
        Assertions.assertEquals(0, this.requests);
        this.tracker.onMessage("Profile ID: " + MANGO);
        this.advance(300);
        Assertions.assertEquals(0, this.requests);

        this.tracker.onLocation(Optional.of("miniC"));
        this.advance(200);
        this.tracker.onLocation(Optional.empty());
        this.tracker.onMessage("Profile ID: " + PEAR);
        this.advance(100);
        Assertions.assertEquals(1, this.requests);
        Assertions.assertTrue(this.tracker.status().lastKnownId().isEmpty());
        Assertions.assertTrue(this.notices.isEmpty());

        this.tracker.onLocation(Optional.of("miniD"));
        this.advance(200);
        this.enabled = false;
        this.tracker.refreshEnabled();
        this.advance(100);
        Assertions.assertEquals(2, this.requests);
        Assertions.assertTrue(this.notices.isEmpty());
        this.enabled = true;
        this.tracker.refreshEnabled();
        this.advance(200);
        Assertions.assertEquals(3, this.requests);
    }

    @Test
    void forcedResetClearsTheBaselineEvenWhenTheCommandCannotBeSent() {
        this.tracker.onLocation(Optional.of("miniA"));
        this.tracker.onMessage("Profile ID: " + MANGO);
        this.canSend = false;
        this.tracker.forceReset();

        Assertions.assertEquals(List.of(Optional.empty()), this.identitiesAtReset);
        Assertions.assertTrue(this.tracker.status().lastKnownId().isEmpty());
        Assertions.assertEquals(1, this.requests);
        Assertions.assertEquals(2, this.notices.size());
        Assertions.assertFalse(this.notices.getFirst().offerReset());
        Assertions.assertTrue(this.notices.getLast().offerReset());
        this.advance(1000);
        Assertions.assertEquals(2, this.notices.size());

        this.canSend = true;
        this.tracker.forceReset();
        this.tracker.onMessage("Profile ID: " + PEAR);
        this.advance(100);
        Assertions.assertEquals(2, this.identitiesAtReset.size());
        Assertions.assertEquals(Optional.of(PEAR), this.tracker.status().lastKnownId());
        Assertions.assertEquals(ProfileTracker.Verification.Verified, this.tracker.status().verification());
        Assertions.assertEquals(3, this.notices.size());
    }

    @Test
    void detectsIronmanFromTabListAndScoreboardWithoutChatFalseNormalAndHonorsManualOverride() {
        var tabList = new ArrayList<String>();
        var scoreboard = new ArrayList<String>();
        var preference = new ProfileMode.Preference[]{ProfileMode.Preference.Auto};
        var modeEvents = new ArrayList<ProfileMode>();
        var modeNotices = new ArrayList<ProfileTracker.Notice>();
        var modeTracker = new ProfileTracker(
            () -> true,
            (delay, task) -> this.tasks.add(new Scheduled(this.tick + delay, task)),
            () -> true,
            () -> {},
            modeNotices::add,
            () -> List.copyOf(tabList),
            () -> List.copyOf(scoreboard),
            () -> preference[0],
            modeEvents::add);

        Assertions.assertEquals(ProfileMode.Normal, modeTracker.effectiveMode());
        long rev0 = modeTracker.modeChanges().revision();

        // Hypixel sends "You are playing on profile: Papaya" WITHOUT "(Ironman)" on solo Ironman profiles;
        // chat alone must never lock the profile to Normal before Tab List is polled.
        modeTracker.onLocation(Optional.of("miniA"));
        modeTracker.onMessage("You are playing on profile: Papaya");
        tabList.addAll(List.of("Area: Private Island", "Profile: Papaya ♲", "Skills: Foraging 1"));
        modeTracker.pollProfileMode();
        Assertions.assertEquals(ProfileMode.Ironman, modeTracker.effectiveMode());
        Assertions.assertEquals(Optional.of(ProfileMode.Ironman), modeTracker.detectedMode());
        Assertions.assertTrue(modeTracker.modeChanges().revision() > rev0);
        Assertions.assertTrue(modeNotices.stream()
            .anyMatch(n -> n.action() == ProfileTracker.Notice.Action.SwitchToNormal));

        // Scoreboard omitting Ironman badge must not downgrade Tab List-confirmed Ironman.
        scoreboard.addAll(List.of("Late Spring 4th", "Purse: 1,234,567"));
        modeTracker.pollProfileMode();
        Assertions.assertEquals(ProfileMode.Ironman, modeTracker.effectiveMode());

        // Manual override takes precedence over detected mode.
        preference[0] = ProfileMode.Preference.Normal;
        modeTracker.refreshModePreference();
        Assertions.assertEquals(ProfileMode.Normal, modeTracker.effectiveMode());

        preference[0] = ProfileMode.Preference.Auto;
        modeTracker.refreshModePreference();
        Assertions.assertEquals(ProfileMode.Ironman, modeTracker.effectiveMode());

        // Disconnect clears detected mode back to auto default Normal.
        modeTracker.onLocation(Optional.empty());
        Assertions.assertEquals(ProfileMode.Normal, modeTracker.effectiveMode());
        Assertions.assertTrue(modeTracker.detectedMode().isEmpty());

        // Scoreboard fallback detects Ironman when Tab List lacks the Profile widget, and ordinary
        // scoreboard frames without the badge do not downgrade it.
        modeTracker.onLocation(Optional.of("miniB"));
        tabList.clear();
        scoreboard.clear();
        scoreboard.addAll(List.of("♲ Ironman", "Purse: 500"));
        modeTracker.pollProfileMode();
        Assertions.assertEquals(ProfileMode.Ironman, modeTracker.effectiveMode());

        scoreboard.clear();
        scoreboard.addAll(List.of("Purse: 500", "Bits: 50"));
        modeTracker.pollProfileMode();
        Assertions.assertEquals(ProfileMode.Ironman, modeTracker.effectiveMode());

        // Ironman keeps Booster Cookie buy access while blocking selling and other Bazaar products.
        Assertions.assertTrue(ProfileMode.Normal.canTradeOnBazaar("DIAMOND"));
        Assertions.assertTrue(ProfileMode.Normal.canBuyOnBazaar("DIAMOND"));
        Assertions.assertTrue(ProfileMode.Normal.canSellOnBazaar("DIAMOND"));
        Assertions.assertTrue(ProfileMode.Ironman.canTradeOnBazaar("BOOSTER_COOKIE"));
        Assertions.assertTrue(ProfileMode.Ironman.canBuyOnBazaar("BOOSTER_COOKIE"));
        Assertions.assertFalse(ProfileMode.Ironman.canSellOnBazaar("BOOSTER_COOKIE"));
        Assertions.assertFalse(ProfileMode.Ironman.canTradeOnBazaar("DIAMOND"));
    }

    @Test
    void preservesIncomingTabListIronmanAcrossProfileIdChangeAndClearsWhenSwitchingToNormal() {
        var tabList = new ArrayList<String>();
        var modeNotices = new ArrayList<ProfileTracker.Notice>();
        var modeTracker = new ProfileTracker(
            () -> true,
            (delay, task) -> this.tasks.add(new Scheduled(this.tick + delay, task)),
            () -> true,
            () -> {},
            modeNotices::add,
            () -> List.copyOf(tabList),
            List::of,
            () -> ProfileMode.Preference.Auto,
            _ -> {});

        // Profile MANGO verified as Normal.
        modeTracker.onLocation(Optional.of("miniA"));
        tabList.add("Profile: Mango");
        modeTracker.onMessage("Profile ID: " + MANGO);
        Assertions.assertEquals(ProfileMode.Normal, modeTracker.effectiveMode());
        Assertions.assertEquals(Optional.of(ProfileMode.Normal), modeTracker.detectedMode());

        // Switching to Ironman profile PEAR: Tab List detects Ironman BEFORE Profile ID arrives ->
        // Profile ID must preserve Ironman without resetting to Normal or repeating the notice.
        modeNotices.clear();
        modeTracker.onLocation(Optional.of("miniB"));
        tabList.clear();
        tabList.add("Profile: Papaya ♲");
        modeTracker.pollProfileMode();
        Assertions.assertEquals(ProfileMode.Ironman, modeTracker.effectiveMode());
        long noticesBeforeId = modeNotices.stream()
            .filter(n -> n.action() == ProfileTracker.Notice.Action.SwitchToNormal).count();
        Assertions.assertEquals(1L, noticesBeforeId);

        modeTracker.onMessage("Profile ID: " + PEAR);
        Assertions.assertEquals(ProfileMode.Ironman, modeTracker.effectiveMode());
        Assertions.assertEquals(Optional.of(ProfileMode.Ironman), modeTracker.detectedMode());
        long noticesAfterId = modeNotices.stream()
            .filter(n -> n.action() == ProfileTracker.Notice.Action.SwitchToNormal).count();
        Assertions.assertEquals(1L, noticesAfterId);

        // Switching back to MANGO: Profile ID arrives BEFORE Tab List updates -> clears old Ironman,
        // then Tab List confirms Normal.
        modeTracker.onLocation(Optional.of("miniC"));
        tabList.clear();
        modeTracker.onMessage("Profile ID: " + MANGO);
        Assertions.assertEquals(ProfileMode.Normal, modeTracker.effectiveMode());
        Assertions.assertTrue(modeTracker.detectedMode().isEmpty());

        tabList.add("Profile: Mango");
        modeTracker.pollProfileMode();
        Assertions.assertEquals(ProfileMode.Normal, modeTracker.effectiveMode());
        Assertions.assertEquals(Optional.of(ProfileMode.Normal), modeTracker.detectedMode());
    }

    private void recordReset() {
        this.identitiesAtReset.add(this.tracker.status().lastKnownId());
    }

    private void advance(int ticks) {
        long target = this.tick + ticks;
        while (!this.tasks.isEmpty() && this.tasks.peek().tick() <= target) {
            var scheduled = this.tasks.remove();
            this.tick = scheduled.tick();
            scheduled.task().run();
        }
        this.tick = target;
    }

    private record Scheduled(long tick, Runnable task) {}
}
