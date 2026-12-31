package com.harbourmaster.tracker;

import static com.harbourmaster.Fixtures.*;
import static org.junit.Assert.*;

import com.harbourmaster.model.ActiveTask;
import com.harbourmaster.model.CourierTask;
import java.util.List;
import org.junit.Test;

public class CompletionTrackerTest {
    private final CompletionTracker tracker = new CompletionTracker();
    private final CourierTask first = courier(1, A, B, 78);
    private final CourierTask second = courier(2, A, B, 78);

    @Test
    public void deliveriesPaidTogetherEachCount() {
        tracker.observe(A, List.of(loaded(first), loaded(second)), 3);
        assertEquals(List.of(first, second), tracker.observe(B, List.of(), 5));
    }

    @Test
    public void unclaimedRewardsCountOnceWhenClaimed() {
        ActiveTask delivered = new ActiveTask(1, 1, first, first.quantity, first.quantity);
        tracker.observe(A, List.of(loaded(first)), 0);
        assertTrue(tracker.observe(B, List.of(delivered), 1).isEmpty());
        assertEquals(List.of(first), tracker.observe(B, List.of(), 1));
        assertTrue(tracker.observe(B, List.of(), 1).isEmpty());
    }

    @Test
    public void cancelledTasksAndLoggingOutDoNotCount() {
        tracker.observe(B, List.of(loaded(first)), 2);
        assertTrue(tracker.observe(B, List.of(), 2).isEmpty());
        tracker.observe(B, List.of(loaded(second)), 2);
        tracker.pause();
        assertTrue(tracker.observe(B, List.of(), 3).isEmpty());
    }

    @Test
    public void aDeliveryAcrossTheDailyResetStillCounts() {
        tracker.observe(A, List.of(loaded(first)), 200);
        assertEquals(List.of(first), tracker.observe(B, List.of(), 1));
    }
}
