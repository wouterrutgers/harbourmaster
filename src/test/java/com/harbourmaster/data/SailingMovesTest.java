package com.harbourmaster.data;

import static org.junit.Assert.assertEquals;

import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

public class SailingMovesTest {
    @Test
    public void cachedTrackUsesRoundedHullVelocitiesAndOnlyStopsForTheSharpTurn() {
        List<WorldPoint> track = List.of(
                new WorldPoint(20, 20, 0),
                new WorldPoint(29, 11, 0),
                new WorldPoint(40, 6, 0),
                new WorldPoint(43, 6, 0),
                new WorldPoint(43, 9, 0));

        // The fastest hull covers nine diagonal tiles in four ticks. The two gentle
        // turns happen while moving, then turning from east to north adds three ticks.
        assertEquals(4 + 4 + 1 + 1 + 3, new SailingMoves(3).travelTicks(track), 1e-9);
        assertEquals(9 + 8 + 2 + 2 + 3, new SailingMoves(1.5).travelTicks(track), 1e-9);
    }
}
