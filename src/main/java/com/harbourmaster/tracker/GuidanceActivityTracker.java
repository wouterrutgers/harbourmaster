package com.harbourmaster.tracker;

import java.time.Instant;

public final class GuidanceActivityTracker {
    private Instant lastActivity = Instant.MIN;
    private boolean wasActive;

    public boolean update(boolean hasTasks, boolean browsingNoticeboard, int timeoutSeconds, Instant now) {
        boolean active = hasTasks || browsingNoticeboard;
        if (active || wasActive) {
            lastActivity = now;
        }
        wasActive = active;
        return now.isBefore(lastActivity.plusSeconds(timeoutSeconds));
    }

    public void clear() {
        lastActivity = Instant.MIN;
        wasActive = false;
    }
}
