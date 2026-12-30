package com.github.lutzluca.btrbz.core.runtime;

import com.github.lutzluca.btrbz.core.runtime.BoosterCookieTracker.Evidence;
import com.github.lutzluca.btrbz.core.runtime.BoosterCookieTracker.State;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class BoosterCookieTrackerTest {

    @Test
    void parsesFooterAndWidgetDurationsAndConfirmedInactiveWordingOnly() {
        var tabLines = new ArrayList<String>();
        var observed = new ArrayList<State>();
        var tracker = new BoosterCookieTracker(() -> true, () -> List.copyOf(tabLines), observed::add);

        // Outside confirmed SkyBlock stays Unknown and fails open.
        tracker.onTabFooterText("Cookie Buff\nNot active!\n");
        Assertions.assertEquals(State.Unknown, tracker.state());
        Assertions.assertTrue(tracker.allowsRemoteAccess());

        tracker.onLocation(Optional.of("miniA"));
        long rev0 = tracker.changes().revision();

        // Active multi-unit footer duration.
        tracker.onTabFooterText("Active Effects\nNo effects active.\n\nCookie Buff\n10 months, 19 days\n");
        Assertions.assertEquals(State.Active, tracker.state());
        Assertions.assertEquals(Evidence.TabFooter, tracker.status().evidence());
        Assertions.assertEquals(Optional.of("10 months, 19 days"), tracker.status().durationText());
        Assertions.assertTrue(tracker.allowsRemoteAccess());
        Assertions.assertTrue(tracker.changes().revision() > rev0);

        // Confirmed inactive wording marks Inactive and blocks remote shortcuts.
        tracker.onTabFooterText("Cookie Buff\nNot active! Obtain booster cookies from the\ncommunity shop\n");
        Assertions.assertEquals(State.Inactive, tracker.state());
        Assertions.assertFalse(tracker.allowsRemoteAccess());

        // Unfamiliar or zero-duration text never overrides a state or infers inactivity.
        tracker.onLocation(Optional.of("miniB"));
        Assertions.assertEquals(State.Unknown, tracker.state());
        tracker.onTabFooterText("Cookie Buff\nLoading...\n");
        Assertions.assertEquals(State.Unknown, tracker.state());
        tracker.onTabFooterText("Cookie Buff\n0s\n");
        Assertions.assertEquals(State.Unknown, tracker.state());

        // Tab widget active duration and confirmed inactive wording.
        tabLines.addAll(List.of("Area: Hub", "Cookie Buff: 140d 8h 35m 36s"));
        tracker.pollTabWidget();
        Assertions.assertEquals(State.Active, tracker.state());
        Assertions.assertEquals(Evidence.TabWidget, tracker.status().evidence());

        tabLines.clear();
        tabLines.add("Cookie Buff: Not active!");
        tracker.pollTabWidget();
        Assertions.assertEquals(State.Inactive, tracker.state());
        Assertions.assertFalse(tracker.allowsRemoteAccess());
    }

    @Test
    void chatEventsTakeEffectImmediatelyAndIgnoreUnchangedStaleEvidenceUntilUpdated() {
        var tabLines = new ArrayList<String>();
        var tracker = new BoosterCookieTracker(() -> true, () -> List.copyOf(tabLines));
        tracker.onLocation(Optional.of("miniA"));

        tabLines.add("Cookie Buff: Not active!");
        tracker.pollTabWidget();
        tracker.onTabFooterText("Cookie Buff\nNot active!\n");
        Assertions.assertEquals(State.Inactive, tracker.state());

        // Eating a cookie immediately activates remote access even before tab list updates.
        tracker.onMessage("You consumed a Booster Cookie! Yummy!");
        Assertions.assertEquals(State.Active, tracker.state());
        Assertions.assertEquals(Evidence.ChatConsumed, tracker.status().evidence());
        Assertions.assertTrue(tracker.allowsRemoteAccess());

        // Unchanged stale widget and duplicate footer lines must not revert chat state.
        tracker.pollTabWidget();
        tracker.onTabFooterText("Cookie Buff\nNot active!\n");
        Assertions.assertEquals(State.Active, tracker.state());

        // Fresh changed footer supersedes chat state, while unchanged stale widget text still stays suppressed.
        tracker.onTabFooterText("Cookie Buff\n4 days\n");
        Assertions.assertEquals(State.Active, tracker.state());
        Assertions.assertEquals(Evidence.TabFooter, tracker.status().evidence());
        Assertions.assertEquals(Optional.of("4 days"), tracker.status().durationText());

        tracker.pollTabWidget();
        Assertions.assertEquals(State.Active, tracker.state());
        Assertions.assertTrue(tracker.allowsRemoteAccess());

        // Fresh footer change without chat also prevents an unchanged stale widget line from reverting it.
        tracker.onLocation(Optional.of("miniB"));
        tabLines.clear();
        tabLines.add("Cookie Buff: Not active!");
        tracker.pollTabWidget();
        tracker.onTabFooterText("Cookie Buff\nNot active!\n");
        Assertions.assertEquals(State.Inactive, tracker.state());
        tracker.onTabFooterText("Cookie Buff\n4 days\n");
        Assertions.assertEquals(State.Active, tracker.state());
        tracker.pollTabWidget();
        Assertions.assertEquals(State.Active, tracker.state());

        // Server cookie-required rejection immediately marks Inactive and ignores stale active widget text.
        tabLines.clear();
        tabLines.add("Cookie Buff: 4d 0h");
        tracker.pollTabWidget();
        tracker.onMessage("You need the Cookie Buff active to use this feature!");
        Assertions.assertEquals(State.Inactive, tracker.state());
        Assertions.assertEquals(Evidence.ChatRequired, tracker.status().evidence());
        Assertions.assertFalse(tracker.allowsRemoteAccess());

        tracker.pollTabWidget();
        Assertions.assertEquals(State.Inactive, tracker.state());

        // Fresh updated widget text supersedes rejection.
        tabLines.clear();
        tabLines.add("Cookie Buff: 3d 23h");
        tracker.pollTabWidget();
        Assertions.assertEquals(State.Active, tracker.state());
    }

    @Test
    void firstLaggingWidgetPollAfterServerJoinDoesNotReverseChatOrFooterState() {
        var tabLines = new ArrayList<String>();
        var tracker = new BoosterCookieTracker(() -> true, () -> List.copyOf(tabLines));
        tracker.onLocation(Optional.of("miniA"));

        // Player consumes a cookie before pollTabWidget() has ever run on this server,
        // while the tab widget already holds a stale inactive line.
        tabLines.add("Cookie Buff: Not active!");
        tracker.onMessage("You consumed a Booster Cookie!");
        Assertions.assertEquals(State.Active, tracker.state());

        tracker.pollTabWidget();
        Assertions.assertEquals(State.Active, tracker.state());

        // Also handle the case where the tab list was empty when footer arrived,
        // then the first lagging widget line appears on the next poll.
        tracker.onLocation(Optional.of("miniB"));
        tabLines.clear();
        tracker.onTabFooterText("Cookie Buff\n4 days\n");
        Assertions.assertEquals(State.Active, tracker.state());

        tabLines.add("Cookie Buff: Not active!");
        tracker.pollTabWidget();
        Assertions.assertEquals(State.Active, tracker.state());
    }

    @Test
    void serverChangeDisconnectAndDisableResetToUnknownAndFailOpen() {
        boolean[] enabled = {true};
        var tracker = new BoosterCookieTracker(() -> enabled[0], List::of);
        tracker.onLocation(Optional.of("miniA"));
        tracker.onMessage("You need the Cookie Buff active to use this feature!");
        Assertions.assertEquals(State.Inactive, tracker.state());
        Assertions.assertFalse(tracker.allowsRemoteAccess());

        tracker.onLocation(Optional.of("miniB"));
        Assertions.assertEquals(State.Unknown, tracker.state());
        Assertions.assertTrue(tracker.allowsRemoteAccess());

        tracker.onMessage("You need the Cookie Buff active to use this feature!");
        Assertions.assertEquals(State.Inactive, tracker.state());

        enabled[0] = false;
        tracker.refreshEnabled();
        Assertions.assertEquals(State.Unknown, tracker.state());
        Assertions.assertTrue(tracker.allowsRemoteAccess());

        // Ignored while disabled.
        tracker.onMessage("You need the Cookie Buff active to use this feature!");
        Assertions.assertEquals(State.Unknown, tracker.state());

        enabled[0] = true;
        tracker.refreshEnabled();
        tracker.onMessage("You need the Cookie Buff active to use this feature!");
        Assertions.assertEquals(State.Inactive, tracker.state());

        tracker.onLocation(Optional.empty());
        Assertions.assertEquals(State.Unknown, tracker.state());
        Assertions.assertTrue(tracker.allowsRemoteAccess());
    }

    @Test
    void replaysFooterReceivedBetweenJoinAndLocationWithoutLeakingAcrossServers() {
        boolean[] enabled = {true};
        var tracker = new BoosterCookieTracker(() -> enabled[0], List::of);

        // Order 1: JOIN -> TabFooter -> Location (common on Hypixel transfers).
        tracker.onPlayJoin();
        tracker.onTabFooterText("Cookie Buff\nNot active! Obtain booster cookies from the\n");
        Assertions.assertEquals(State.Unknown, tracker.state());
        tracker.onLocation(Optional.of("mini10E"));
        Assertions.assertEquals(State.Inactive, tracker.state());
        Assertions.assertEquals(Evidence.TabFooter, tracker.status().evidence());
        Assertions.assertFalse(tracker.allowsRemoteAccess());

        // Order 2: JOIN -> Location -> TabFooter never leaks the previous server's footer.
        tracker.onPlayJoin();
        Assertions.assertEquals(State.Unknown, tracker.state());
        tracker.onLocation(Optional.of("mini90BS"));
        Assertions.assertEquals(State.Unknown, tracker.state());
        Assertions.assertTrue(tracker.allowsRemoteAccess());
        tracker.onTabFooterText("Cookie Buff\n1 day, 15 hours\n");
        Assertions.assertEquals(State.Active, tracker.state());
        Assertions.assertEquals(Optional.of("1 day, 15 hours"), tracker.status().durationText());

        // Same-server disable then re-enable restores the current server's footer immediately.
        enabled[0] = false;
        tracker.refreshEnabled();
        Assertions.assertEquals(State.Unknown, tracker.state());
        enabled[0] = true;
        tracker.refreshEnabled();
        Assertions.assertEquals(State.Active, tracker.state());

        // Joining a non-SkyBlock lobby drops any pending footer instead of applying it.
        tracker.onPlayJoin();
        tracker.onTabFooterText("Cookie Buff\nNot active!\n");
        tracker.onLocation(Optional.empty());
        Assertions.assertEquals(State.Unknown, tracker.state());

        // Disconnect clears cached footer so a later join starts clean.
        tracker.onPlayJoin();
        tracker.onTabFooterText("Cookie Buff\nNot active!\n");
        tracker.onDisconnect();
        tracker.onLocation(Optional.of("miniA"));
        Assertions.assertEquals(State.Unknown, tracker.state());
    }

    @Test
    void disconnectEventDefersStateResetToClientThreadAndRecoversIfQueuedTaskIsDropped() {
        var clientQueue = new ArrayDeque<Runnable>();
        var states = new ArrayList<State>();
        var tracker = new BoosterCookieTracker(() -> true, List::of, states::add, clientQueue::add);

        tracker.onLocation(Optional.of("miniA"));
        tracker.onTabFooterText("Cookie Buff\n4 days\n");
        Assertions.assertEquals(State.Active, tracker.state());

        // Netty disconnect event must not mutate state directly; it defers to the client executor.
        tracker.onDisconnectEvent();
        Assertions.assertEquals(State.Active, tracker.state());
        Assertions.assertEquals(1, clientQueue.size());

        // Simulating Minecraft.disconnect().dropAllTasks() discards the queued runnable.
        clientQueue.clear();
        Assertions.assertEquals(State.Active, tracker.state());

        // Pending reset still drains cleanly on the client thread.
        tracker.drainPendingDisconnect();
        Assertions.assertEquals(State.Unknown, tracker.state());

        // A stale queued disconnect callback after a newer join must not clobber the new join.
        tracker.onLocation(Optional.of("miniB"));
        tracker.onTabFooterText("Cookie Buff\nNot active!\n");
        Assertions.assertEquals(State.Inactive, tracker.state());

        tracker.onDisconnectEvent();
        Assertions.assertEquals(1, clientQueue.size());

        // New join runs before the stale queued disconnect task and consumes the pending reset first.
        tracker.onPlayJoin();
        tracker.onLocation(Optional.of("miniC"));
        tracker.onTabFooterText("Cookie Buff\n2 days\n");
        Assertions.assertEquals(State.Active, tracker.state());

        clientQueue.remove().run();
        Assertions.assertEquals(State.Active, tracker.state());
    }
}
