package moe.frisk.myhooks.nn;

final class IdlePausePolicy {
    enum TimingState {
        TIMING,
        NOT_TIMING,
        UNKNOWN
    }

    static final long IDLE_MS = 3 * 60_000L;
    static final long RETRY_MS = 30_000L;
    static final long MISSING_GRACE_MS = 10_000L;

    private long idleSince = -1;
    private long missingSince = -1;
    private long retryAt;
    private boolean inFlight;
    private boolean stopRequested;
    private boolean idleNotified;
    private boolean notifyIdleStart;

    boolean update(long now, TimingState state, boolean accelerating, boolean stoppedByUser) {
        notifyIdleStart = false;
        if (state == TimingState.NOT_TIMING) {
            clearState();
            return false;
        }
        if (state == TimingState.UNKNOWN) {
            if (stoppedByUser) {
                stopRequested = true;
                if (idleSince < 0) idleSince = now;
            } else if (accelerating) {
                resetIdle();
                return false;
            }
            if (idleSince < 0 && !stopRequested) {
                missingSince = -1;
                return false;
            }
            if (missingSince < 0) missingSince = now;
            if (now - missingSince >= MISSING_GRACE_MS) {
                clearState();
            }
            return false;
        }

        missingSince = -1;
        if (accelerating) {
            idleSince = -1;
            idleNotified = false;
        } else if (idleSince < 0) {
            idleSince = now;
            idleNotified = false;
        }
        if (stoppedByUser) stopRequested = true;
        if (inFlight || now < retryAt) return false;
        if (!stoppedByUser && (accelerating || idleSince < 0
            || (!stopRequested && now - idleSince < IDLE_MS))) {
            if (!accelerating && !stopRequested && idleSince >= 0 && !idleNotified) {
                idleNotified = true;
                notifyIdleStart = true;
            }
            return false;
        }
        inFlight = true;
        return true;
    }

    void completed(long now) {
        inFlight = false;
        retryAt = now + RETRY_MS;
    }

    void resetIdle() {
        idleSince = -1;
        missingSince = -1;
        idleNotified = false;
        notifyIdleStart = false;
    }

    void accelerationStarted() {
        resetIdle();
        stopRequested = false;
    }

    boolean isStopRequested() {
        return stopRequested;
    }

    boolean isInFlight() {
        return inFlight;
    }

    long remainingIdleMs(long now) {
        if (idleSince < 0 || inFlight || stopRequested || now < retryAt) return -1;
        return Math.max(0L, idleSince + IDLE_MS - now);
    }

    long remainingRetryMs(long now) {
        if (idleSince < 0 || inFlight || now >= retryAt) return -1;
        return retryAt - now;
    }

    boolean consumeIdleStartNotification() {
        if (!notifyIdleStart) return false;
        notifyIdleStart = false;
        return true;
    }

    long deadline(long now) {
        if (idleSince < 0 || inFlight) return -1;
        long target = Math.max(idleSince + (stopRequested ? 0 : IDLE_MS), retryAt);
        if (missingSince >= 0 && target <= now) {
            return missingSince + MISSING_GRACE_MS;
        }
        return target;
    }

    private void clearState() {
        idleSince = -1;
        missingSince = -1;
        retryAt = 0;
        stopRequested = false;
        idleNotified = false;
        notifyIdleStart = false;
    }
}
