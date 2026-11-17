package com.saleh.lumatangle.core;

import java.util.concurrent.atomic.AtomicLong;

/** Local test events only. Contains no network provider, SDK, timers, or gameplay references. */
public final class RewardPreview {
    public enum Phase { IDLE, LOADING, READY, PRESENTING }

    private static final AtomicLong NEXT_TOKEN = new AtomicLong(1);
    private final boolean enabled;
    private boolean consent;
    private boolean foreground = true;
    private boolean rewardEarned;
    private long activeToken;
    private Phase phase = Phase.IDLE;

    /** A release build cannot enable the preview, even when testModeEnabled is true. */
    public RewardPreview(boolean testModeEnabled, boolean releaseBuild) {
        enabled = testModeEnabled && !releaseBuild;
    }

    public boolean isEnabled() { return enabled; }
    public synchronized boolean hasConsent() { return consent; }
    public synchronized boolean isRewardEarned() { return rewardEarned; }
    public synchronized boolean isPresenting() { return phase == Phase.PRESENTING; }
    public synchronized Phase phase() { return phase; }

    public synchronized void setConsent(boolean allowed) {
        consent = enabled && allowed;
        // A fresh choice invalidates a prior request, including an old earned callback.
        cancel();
    }

    public synchronized void setForeground(boolean active) {
        foreground = active;
        if (!active) cancel();
    }

    public synchronized boolean canRequest() {
        return enabled && consent && foreground && !rewardEarned && phase == Phase.IDLE
                && NEXT_TOKEN.get() > 0 && NEXT_TOKEN.get() < Long.MAX_VALUE;
    }

    /** A positive opaque token identifies one request. Zero means no request was accepted. */
    public synchronized long request() {
        if (!canRequest()) return 0;
        activeToken = NEXT_TOKEN.getAndIncrement();
        if (activeToken <= 0 || activeToken == Long.MAX_VALUE) {
            cancel();
            return 0;
        }
        phase = Phase.LOADING;
        return activeToken;
    }

    public synchronized boolean loaded(long token) {
        if (!eligible(token) || phase != Phase.LOADING) return false;
        phase = Phase.READY;
        return true;
    }

    public synchronized boolean present(long token) {
        if (!eligible(token) || phase != Phase.READY) return false;
        phase = Phase.PRESENTING;
        return true;
    }

    /** Only the current explicit earned event returns true, once. The caller persists its cosmetic. */
    public synchronized boolean earned(long token) {
        if (!eligible(token) || phase != Phase.PRESENTING || rewardEarned) return false;
        rewardEarned = true;
        return true;
    }

    /** Closing an unfinished preview never earns its decoration. */
    public synchronized boolean dismiss(long token) {
        if (token <= 0 || token != activeToken) return false;
        cancel();
        return true;
    }

    public synchronized void cancel() {
        activeToken = 0;
        phase = Phase.IDLE;
    }

    private boolean eligible(long token) {
        return enabled && consent && foreground && token > 0 && token == activeToken;
    }
}
