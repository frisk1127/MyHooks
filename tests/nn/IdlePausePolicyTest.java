package moe.frisk.myhooks.nn;

public final class IdlePausePolicyTest {
    private static int checks;
    public static void main(String[] args) {
        IdlePausePolicy idle = new IdlePausePolicy();
        check(!idle.update(0, true, false, false), "start idle window");
        check(idle.deadline() == 180_000, "three minute deadline");
        check(!idle.update(179_999, true, false, false), "never pause early");
        check(idle.update(180_000, true, false, false), "pause at three minutes");
        check(!idle.update(190_000, true, false, true), "one request in flight");
        idle.completed(200_000);
        check(!idle.update(229_999, true, false, false), "retry backoff");
        check(idle.update(230_000, true, false, false), "retry after failure");

        IdlePausePolicy restart = new IdlePausePolicy();
        restart.update(0, true, false, false);
        check(!restart.update(179_000, true, true, false), "acceleration cancels timeout");
        check(restart.deadline() == -1, "no idle alarm while accelerating");
        restart.update(180_000, true, false, false);
        check(!restart.update(359_999, true, false, false), "new continuous window");
        check(restart.update(360_000, true, false, false), "pause after new window");

        IdlePausePolicy toggle = new IdlePausePolicy();
        toggle.update(0, true, false, false);
        check(!toggle.update(170_000, false, false, true), "paused or disabled is inert");
        check(toggle.deadline() == -1, "paused cancels alarm");
        toggle.update(200_000, true, false, false);
        check(!toggle.update(379_999, true, false, false), "resume gets full window");
        check(toggle.update(380_000, true, false, false), "resume timeout");

        IdlePausePolicy stop = new IdlePausePolicy();
        check(stop.update(100, true, true, true), "stop confirmation pauses immediately");
        stop.resetIdle();
        stop.update(200, true, false, false);
        stop.completed(1_000);
        check(stop.deadline() == 31_000, "failed stop retries after 30 seconds");
        check(!stop.update(30_999, true, false, false), "stop retry does not flood");
        stop.accelerationStarted();
        check(!stop.update(31_000, true, true, false), "restarted acceleration cancels stop retry");
        stop.update(32_000, true, false, false);
        check(stop.deadline() == 212_000, "short acceleration also resets window");

        IdlePausePolicy sleeping = new IdlePausePolicy();
        sleeping.update(1_000, true, false, false);
        check(sleeping.update(601_000, true, false, false), "elapsed clock includes sleep");
        sleeping.completed(602_000);
        check(!sleeping.update(603_000, false, false, false), "successful pause clears deadline");
        check(sleeping.deadline() == -1, "no alarm after success");
        System.out.println("IdlePausePolicy: " + checks + " checks passed");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
}
