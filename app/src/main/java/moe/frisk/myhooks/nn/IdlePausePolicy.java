package moe.frisk.myhooks.nn;

final class IdlePausePolicy {
    static final long IDLE_MS = 3 * 60_000L;
    static final long RETRY_MS = 30_000L;

    private long idleSince = -1;
    private long retryAt;
    private boolean inFlight;
    private boolean stopRequested;

    boolean update(long now, boolean timing, boolean accelerating, boolean stoppedByUser) {
        if (!timing || accelerating) idleSince = -1;
        else if (idleSince < 0) idleSince = now;
        if (!timing) {
            retryAt = 0;
            stopRequested = false;
        } else if (stoppedByUser) {
            stopRequested = true;
        }
        if (!timing || inFlight || now < retryAt) return false;
        if (!stoppedByUser && (accelerating || idleSince < 0
            || (!stopRequested && now - idleSince < IDLE_MS))) return false;
        inFlight = true;
        return true;
    }

    void completed(long now) {
        inFlight = false;
        retryAt = now + RETRY_MS;
    }

    void resetIdle() {
        idleSince = -1;
    }

    void accelerationStarted() {
        resetIdle();
        stopRequested = false;
    }

    long deadline() {
        return idleSince < 0 || inFlight ? -1
            : Math.max(idleSince + (stopRequested ? 0 : IDLE_MS), retryAt);
    }
}
