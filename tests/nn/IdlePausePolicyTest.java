package moe.frisk.myhooks.nn;

import moe.frisk.myhooks.nn.IdlePausePolicy.TimingState;

public final class IdlePausePolicyTest {
    private static int checks;
    public static void main(String[] args) {
        IdlePausePolicy idle = new IdlePausePolicy();
        check(!idle.update(0, TimingState.TIMING, false, false), "start idle window");
        check(idle.deadline(0) == 180_000, "three minute deadline");
        check(!idle.update(179_999, TimingState.TIMING, false, false), "never pause early");
        check(idle.update(180_000, TimingState.TIMING, false, false), "pause at three minutes");
        check(!idle.update(190_000, TimingState.TIMING, false, true), "one request in flight");
        idle.completed(200_000);
        check(!idle.update(229_999, TimingState.TIMING, false, false), "retry backoff");
        check(idle.update(230_000, TimingState.TIMING, false, false), "retry after failure");

        IdlePausePolicy restart = new IdlePausePolicy();
        restart.update(0, TimingState.TIMING, false, false);
        check(!restart.update(179_000, TimingState.TIMING, true, false), "acceleration cancels timeout");
        check(restart.deadline(179_000) == -1, "no idle alarm while accelerating");
        restart.update(180_000, TimingState.TIMING, false, false);
        check(!restart.update(359_999, TimingState.TIMING, false, false), "new continuous window");
        check(restart.update(360_000, TimingState.TIMING, false, false), "pause after new window");

        IdlePausePolicy toggle = new IdlePausePolicy();
        toggle.update(0, TimingState.TIMING, false, false);
        check(!toggle.update(170_000, TimingState.NOT_TIMING, false, true), "paused or disabled is inert");
        check(toggle.deadline(170_000) == -1, "paused cancels alarm");
        toggle.update(200_000, TimingState.TIMING, false, false);
        check(!toggle.update(379_999, TimingState.TIMING, false, false), "resume gets full window");
        check(toggle.update(380_000, TimingState.TIMING, false, false), "resume timeout");

        IdlePausePolicy stop = new IdlePausePolicy();
        check(stop.update(100, TimingState.TIMING, true, true), "stop confirmation pauses immediately");
        stop.resetIdle();
        stop.update(200, TimingState.TIMING, false, false);
        stop.completed(1_000);
        check(stop.deadline(1_000) == 31_000, "failed stop retries after 30 seconds");
        check(!stop.update(30_999, TimingState.TIMING, false, false), "stop retry does not flood");
        stop.accelerationStarted();
        check(!stop.update(31_000, TimingState.TIMING, true, false), "restarted acceleration cancels stop retry");
        stop.update(32_000, TimingState.TIMING, false, false);
        check(stop.deadline(32_000) == 212_000, "short acceleration also resets window");

        IdlePausePolicy sleeping = new IdlePausePolicy();
        sleeping.update(1_000, TimingState.TIMING, false, false);
        check(sleeping.update(601_000, TimingState.TIMING, false, false), "elapsed clock includes sleep");
        sleeping.completed(602_000);
        check(!sleeping.update(603_000, TimingState.NOT_TIMING, false, false), "successful pause clears deadline");
        check(sleeping.deadline(603_000) == -1, "no alarm after success");

        // Transient DB refresh flicker (deleteAll -> insert) preserves idle window
        IdlePausePolicy flicker = new IdlePausePolicy();
        check(!flicker.update(0, TimingState.TIMING, false, false), "flicker start");
        check(!flicker.update(60_000, TimingState.UNKNOWN, false, false), "first db refresh gap");
        check(flicker.deadline(60_000) == 180_000, "deadline kept during db refresh");
        check(!flicker.update(60_007, TimingState.TIMING, false, false), "first db refresh recovered");
        check(!flicker.update(166_000, TimingState.UNKNOWN, false, false), "late db refresh gap");
        check(flicker.deadline(166_000) == 180_000, "deadline still kept");
        check(!flicker.update(166_007, TimingState.TIMING, false, false), "late db refresh recovered");
        check(flicker.update(180_000, TimingState.TIMING, false, false), "pauses on original 180s deadline");

        // Refresh flicker overlapping the 180s boundary pauses once data returns
        IdlePausePolicy boundary = new IdlePausePolicy();
        boundary.update(0, TimingState.TIMING, false, false);
        check(!boundary.update(180_000, TimingState.UNKNOWN, false, false), "never pause while data missing");
        check(boundary.deadline(180_000) == 190_000, "grace deadline avoids immediate alarm loop");
        check(boundary.update(180_007, TimingState.TIMING, false, false), "pauses immediately after data returns");

        // Persistent missing state (e.g. logout) clears idle window after grace period
        IdlePausePolicy logout = new IdlePausePolicy();
        logout.update(0, TimingState.TIMING, false, false);
        check(!logout.update(50_000, TimingState.UNKNOWN, false, false), "logout starts grace");
        check(!logout.update(59_999, TimingState.UNKNOWN, false, false), "within grace");
        check(logout.deadline(59_999) == 180_000, "alarm still active within grace");
        check(!logout.update(60_000, TimingState.UNKNOWN, false, false), "grace expired clears state");
        check(logout.deadline(60_000) == -1, "expired missing state cancels alarm");
        logout.update(70_000, TimingState.TIMING, false, false);
        check(logout.deadline(70_000) == 250_000, "relogin gets full idle window");

        // Stop confirmation during transient refresh still pauses once data returns
        IdlePausePolicy stopDuringRefresh = new IdlePausePolicy();
        check(!stopDuringRefresh.update(1_000, TimingState.UNKNOWN, true, true), "defer stop during refresh");
        check(!stopDuringRefresh.consumeIdleStartNotification(), "no idle start toast for stop confirmation");
        check(stopDuringRefresh.update(1_007, TimingState.TIMING, false, false), "pause after refresh recovers");
        check(!stopDuringRefresh.consumeIdleStartNotification(), "no idle start toast when pausing immediately");

        // Idle start toast fires once per idle window, never on flicker, poll, stop confirmation, or retry
        IdlePausePolicy toast = new IdlePausePolicy();
        check(!toast.update(0, TimingState.TIMING, false, false), "enter idle window");
        check(toast.consumeIdleStartNotification(), "notify on idle window start");
        check(toast.remainingIdleMs(0) == 180_000, "full 180s remaining at start");
        check(toast.remainingIdleMs(50_000) == 130_000, "remaining decreases linearly");
        check(!toast.consumeIdleStartNotification(), "notification consumed");
        check(!toast.update(5_000, TimingState.TIMING, false, false), "regular poll");
        check(!toast.consumeIdleStartNotification(), "no duplicate notification on poll");
        check(!toast.update(60_000, TimingState.UNKNOWN, false, false), "db flicker gap");
        check(toast.remainingIdleMs(60_000) == 120_000, "remaining preserved during db flicker");
        check(!toast.consumeIdleStartNotification(), "no notification during flicker");
        check(!toast.update(60_007, TimingState.TIMING, false, false), "db flicker recover");
        check(!toast.consumeIdleStartNotification(), "no duplicate notification after flicker");
        check(toast.update(180_000, TimingState.TIMING, false, false), "pause at 180s");
        check(toast.isInFlight() && toast.remainingIdleMs(180_000) == -1, "in-flight hides idle countdown");
        check(!toast.consumeIdleStartNotification(), "no start notification when pausing");
        toast.completed(180_500);
        check(!toast.update(185_000, TimingState.TIMING, false, false), "waiting for retry");
        check(toast.remainingRetryMs(185_000) == 25_500, "retry countdown exposed");
        check(!toast.consumeIdleStartNotification(), "no duplicate notification on retry");
        check(!toast.update(186_000, TimingState.NOT_TIMING, false, false), "paused");
        check(toast.remainingIdleMs(186_000) == -1 && toast.remainingRetryMs(186_000) == -1, "paused clears countdowns");
        check(!toast.update(200_000, TimingState.TIMING, false, false), "resume starts fresh window");
        check(toast.consumeIdleStartNotification(), "notify again after resume");
        check(!toast.update(205_000, TimingState.TIMING, true, false), "start accelerating");
        check(toast.remainingIdleMs(205_000) == -1, "accelerating hides countdown");
        check(toast.update(210_000, TimingState.TIMING, true, true), "confirm stop while accelerating");
        check(!toast.update(210_300, TimingState.TIMING, false, false), "vpn stops while pause in flight");
        check(!toast.consumeIdleStartNotification(), "no start notification while stop pause in flight");

        System.out.println("IdlePausePolicy: " + checks + " checks passed");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
}
