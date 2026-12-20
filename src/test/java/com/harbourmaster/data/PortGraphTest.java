package com.harbourmaster.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.TravelStep;
import java.awt.geom.Line2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import net.runelite.api.coords.WorldPoint;
import net.runelite.http.api.RuneLiteAPI;
import org.junit.Test;

public class PortGraphTest {
    @Test
    public void cachedPortalRouteYieldsToFasterDirectSailingCalculatedInTheBackground() {
        WorldPoint entry = SailingShortcut.GWENITH.get(1).approach(BoatSize.SKIFF);
        WorldPoint start = new WorldPoint(entry.getX() + 40, entry.getY(), 0);
        WorldPoint moved = new WorldPoint(start.getX() - 5, start.getY(), 0);
        int[] searches = {0};
        PortGraph graph = new PortGraph(new SailingRouter() {
            @Override
            public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize size) {
                searches[0]++;
                return from.equals(start)
                        ? through(from, new WorldPoint(2800, from.getY(), 0), new WorldPoint(2800, to.getY(), 0), to)
                        : through(from, new WorldPoint(to.getX(), from.getY(), 0), to);
            }

            @Override
            public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize size, int departure, int arrival) {
                searches[0]++;
                return arrival != -1
                        ? through(from, new WorldPoint(to.getX(), from.getY(), 0), to)
                        : through(from, new WorldPoint(2600, from.getY(), 0), new WorldPoint(2600, to.getY(), 0), to);
            }
        });
        graph.setBoatSize(BoatSize.SKIFF);
        graph.setShortcuts(true);
        PortGraph initial = graph.detachedSnapshot(start);
        RouteLeg original = initial.routeFromPosition(start, Port.ALDARIN).orElseThrow();
        assertEquals(entry, original.steps.get(1).points.get(0));
        graph.mergeComputedRoutes(initial);

        int initialSearches = searches[0];
        assertFalse(graph.routeFromPosition(moved, Port.ALDARIN).orElseThrow().sailingOnly());
        assertEquals(initialSearches, searches[0]);
        assertTrue(graph.hasMissingRoutes());

        PortGraph recalculated = graph.detachedSnapshot(moved);
        RouteLeg direct = recalculated.routeFromPosition(moved, Port.ALDARIN).orElseThrow();
        assertTrue(direct.sailingOnly());
        assertTrue(direct.travelTicks() < original.travelTicks());
        graph.mergeComputedRoutes(recalculated);
        int completedSearches = searches[0];
        RouteLeg displayed = graph.routeFromPosition(moved, Port.ALDARIN).orElseThrow();
        assertTrue(displayed.sailingOnly());
        assertEquals(direct.travelTicks(), displayed.travelTicks(), 0);
        assertEquals(completedSearches, searches[0]);
        assertFalse(graph.hasMissingRoutes());
    }

    @Test
    public void portalExitOverlappingTheApproachDoesNotRepeatTheCompletedPortal() {
        SailingShortcut shortcut = SailingShortcut.GWENITH.get(0);
        WorldPoint entry = shortcut.approach(BoatSize.SKIFF);
        WorldPoint exit = shortcut.departure(BoatSize.SKIFF);
        WorldPoint start = new WorldPoint(exit.getX() + 40, exit.getY(), 0);
        int[] searches = {0};
        PortGraph graph = new PortGraph(new SailingRouter() {
            @Override
            public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize size) {
                searches[0]++;
                return through(from, new WorldPoint(3000, from.getY(), 0), new WorldPoint(3000, to.getY(), 0), to);
            }

            @Override
            public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize size, int departure, int arrival) {
                searches[0]++;
                return through(from, new WorldPoint(to.getX(), from.getY(), 0), to);
            }
        });
        graph.setBoatSize(BoatSize.SKIFF);
        graph.setShortcuts(true);
        PortGraph initial = graph.detachedSnapshot(start);
        RouteLeg original = initial.routeFromPosition(start, Port.LUNAR_ISLE).orElseThrow();
        assertEquals(entry, original.steps.get(1).points.get(0));
        graph.mergeComputedRoutes(initial);

        int initialSearches = searches[0];
        WorldPoint afterJump = new WorldPoint(exit.getX() - 4, exit.getY(), 0);
        RouteLeg remaining = graph.routeFromPosition(afterJump, Port.LUNAR_ISLE).orElseThrow();
        assertTrue(remaining.sailingOnly());
        assertEquals(afterJump, remaining.steps.get(0).points.get(0));
        assertTrue(remaining.travelTicks() < original.travelTicks());
        assertEquals(initialSearches, searches[0]);
        assertFalse(graph.hasMissingRoutes());
    }

    private static Optional<RouteLeg> through(WorldPoint... points) {
        double distance = 0;
        for (int index = 1; index < points.length; index++) {
            distance += points[index - 1].distanceTo2D(points[index]);
        }
        List<WorldPoint> path = List.of(points);
        return Optional.of(new RouteLeg(
                null, null, distance, path, new SailingMoves(SailingMoves.DEFAULT_SPEED).travelTicks(path)));
    }

    @Test
    public void followingACachedPortalRouteStillChecksForAFasterPortalFromTheNewPosition() {
        WorldPoint start = new WorldPoint(2200, 3550, 0);
        WorldPoint moved = new WorldPoint(2192, 3550, 0);
        WorldPoint blueEntry = SailingShortcut.GWENITH.get(1).approach(BoatSize.SKIFF);
        int[] searches = {0};
        PortGraph graph = new PortGraph(new SailingRouter() {
            @Override
            public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize size) {
                searches[0]++;
                return Optional.of(new RouteLeg(null, null, 10000, List.of(from, to)));
            }

            @Override
            public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize size, int departure, int arrival) {
                searches[0]++;
                return from.equals(start) && to.equals(blueEntry)
                        ? through(from, new WorldPoint(2600, from.getY(), 0), new WorldPoint(2600, to.getY(), 0), to)
                        : through(from, new WorldPoint(to.getX(), from.getY(), 0), to);
            }
        });
        graph.setBoatSize(BoatSize.SKIFF);
        graph.setShortcuts(true);
        PortGraph initial = graph.detachedSnapshot(start);
        RouteLeg original = initial.routeFromPosition(start, Port.DEEPFIN_POINT).orElseThrow();
        assertEquals(
                SailingShortcut.GWENITH.get(0).approach(BoatSize.SKIFF),
                original.steps.get(1).points.get(0));
        graph.mergeComputedRoutes(initial);

        int initialSearches = searches[0];
        graph.routeFromPosition(moved, Port.DEEPFIN_POINT).orElseThrow();
        assertEquals(initialSearches, searches[0]);
        assertTrue(graph.hasMissingRoutes());

        PortGraph recalculated = graph.detachedSnapshot(moved);
        RouteLeg faster =
                recalculated.routeFromPosition(moved, Port.DEEPFIN_POINT).orElseThrow();
        graph.mergeComputedRoutes(recalculated);
        RouteLeg displayed = graph.routeFromPosition(moved, Port.DEEPFIN_POINT).orElseThrow();
        assertEquals(blueEntry, displayed.steps.get(1).points.get(0));
        assertEquals(faster.travelTicks(), displayed.travelTicks(), 0);
        assertTrue(displayed.travelTicks() < original.travelTicks());
        assertFalse(graph.hasMissingRoutes());
    }

    @Test
    public void portalRouteKeepsSeparateSailingPathsAndAdvancesAfterTheJumpWithoutSearchingAgain() {
        SailingShortcut shortcut = SailingShortcut.GWENITH.get(0);
        WorldPoint entry = shortcut.approach(BoatSize.SKIFF);
        WorldPoint start = new WorldPoint(entry.getX(), entry.getY() + 40, 0);
        int[] searches = {0};
        PortGraph graph = new PortGraph(new SailingRouter() {
            @Override
            public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize boatSize) {
                searches[0]++;
                return Optional.of(new RouteLeg(null, null, 10000, List.of(from, to)));
            }

            @Override
            public Optional<RouteLeg> route(
                    WorldPoint from, WorldPoint to, BoatSize boatSize, int departure, int arrival) {
                searches[0]++;
                if (arrival != -1) {
                    return through(from, to);
                }
                WorldPoint turn = new WorldPoint(to.getX(), from.getY(), 0);
                return through(from, turn, to);
            }
        });
        graph.setBoatSize(BoatSize.SKIFF);
        graph.setShortcuts(true);
        PortGraph background = graph.detachedSnapshot(start);
        RouteLeg route = background.routeFromPosition(start, Port.LUNAR_ISLE).orElseThrow();
        graph.mergeComputedRoutes(background);
        assertEquals(TravelStep.Kind.PORTAL, route.steps.get(1).kind);

        for (int moved : new int[] {4, 8, 12}) {
            RouteLeg remaining = graph.routeFromPosition(
                            new WorldPoint(start.getX(), start.getY() - moved, 0), Port.LUNAR_ISLE)
                    .orElseThrow();
            assertEquals(route.distance - moved, remaining.distance, 0);
            assertEquals(route.travelTicks() - moved / SailingMoves.DEFAULT_SPEED, remaining.travelTicks(), 0);
            assertEquals(TravelStep.Kind.PORTAL, remaining.steps.get(1).kind);
            assertFalse(graph.hasMissingRoutes());
        }
        WorldPoint exit = shortcut.departure(BoatSize.SKIFF);
        RouteLeg atExit =
                graph.routeFromPosition(shortcut.exit, Port.LUNAR_ISLE).orElseThrow();
        assertTrue(atExit.sailingOnly());
        assertEquals(exit, atExit.points.get(0));

        RouteLeg after = graph.routeFromPosition(new WorldPoint(exit.getX() - 4, exit.getY(), 0), Port.LUNAR_ISLE)
                .orElseThrow();
        assertTrue(after.sailingOnly());
        assertEquals(3, searches[0]);

        graph.setShortcuts(false);
        assertTrue(graph.detachedSnapshot(null)
                .route(Port.PRIFDDINAS, Port.LUNAR_ISLE)
                .orElseThrow()
                .sailingOnly());
    }

    @Test
    public void returnJourneyReusesTheComputedRouteInReverse() {
        List<BoatSize> searches = new ArrayList<>();
        WorldPoint bend = new WorldPoint(3000, 3120, 0);
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
                    searches.add(boatSize);
                    return Optional.of(new RouteLeg(null, null, 120, List.of(from, bend, to)));
                })
                .detachedSnapshot(null);

        RouteLeg outward = graph.route(Port.PORT_SARIM, Port.MUSA_POINT).orElseThrow(AssertionError::new);
        RouteLeg returning = graph.route(Port.MUSA_POINT, Port.PORT_SARIM).orElseThrow(AssertionError::new);

        assertEquals(List.of(BoatSize.SLOOP), searches);
        assertEquals(Port.MUSA_POINT, returning.from);
        assertEquals(Port.PORT_SARIM, returning.to);
        assertEquals(
                List.of(Port.MUSA_POINT.navigationLocation, bend, Port.PORT_SARIM.navigationLocation),
                returning.points);
        assertEquals(outward.distance, returning.distance, 0);
        assertEquals(Port.PORT_SARIM.navigationLocation, outward.points.get(0));
    }

    @Test
    public void sloopUsesTheBlackPortalToLunarIsleAndContinuesFromItsExit() {
        PortGraph graph = new PortGraph((from, to, size) -> {
            throw new AssertionError("The bundled route should be available");
        });
        SailingRouteCache.load(BoatSize.SLOOP, RuneLiteAPI.GSON).applyTo(graph);
        graph.setShortcuts(true);

        RouteLeg route = graph.route(Port.PRIFDDINAS, Port.LUNAR_ISLE).orElseThrow();
        assertEquals(TravelStep.Kind.PORTAL, route.steps.get(1).kind);
        RouteLeg remaining = graph.routeFromPosition(SailingShortcut.BLACK.exit, Port.LUNAR_ISLE)
                .orElseThrow();
        assertTrue(remaining.sailingOnly());
        assertEquals(route.steps.get(2).points, remaining.points);
    }

    @Test
    public void routesToPrifddinasLeaveRoomForSteeringPastTheGwenithPortals() {
        PortGraph graph = new PortGraph((from, to, size) -> {
            throw new AssertionError("The bundled route should be available");
        });
        List<WorldPoint> portals =
                List.of(new WorldPoint(2106, 3574, 0), new WorldPoint(2133, 3582, 0), new WorldPoint(2155, 3247, 0));
        for (BoatSize size : BoatSize.values()) {
            graph.setBoatSize(size);
            SailingRouteCache.load(size, RuneLiteAPI.GSON).applyTo(graph);
            for (Port origin : List.of(Port.LUNAR_ISLE, Port.PORT_TYRAS, Port.DEEPFIN_POINT)) {
                List<WorldPoint> points = graph.route(origin, Port.PRIFDDINAS).orElseThrow().points;
                for (int index = 1; index < points.size(); index++) {
                    WorldPoint from = points.get(index - 1);
                    WorldPoint to = points.get(index);
                    Line2D segment = new Line2D.Double(from.getX(), from.getY(), to.getX(), to.getY());
                    for (WorldPoint portal : portals) {
                        assertTrue(
                                size + " from " + origin + " passes too close to " + portal,
                                segment.ptSegDist(portal.getX(), portal.getY()) >= 4 + PortGraph.ROUTE_FOLLOW_DISTANCE);
                    }
                }
            }
        }
    }

    @Test
    public void generatedPortRoutesServeEveryPairForEachBoatSize() {
        SailingMoves moves = new SailingMoves(SailingRouteCache.GENERATION_SPEED);
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
            throw new AssertionError("Precomputed port routes must not search terrain");
        });
        for (BoatSize boatSize : BoatSize.values()) {
            SailingRouteCache.load(boatSize, RuneLiteAPI.GSON).applyTo(graph);
        }

        for (BoatSize boatSize : BoatSize.values()) {
            graph.setBoatSize(boatSize);
            for (Port from : Port.values()) {
                for (Port to : Port.values()) {
                    if (from == to) {
                        continue;
                    }
                    Optional<RouteLeg> outward = graph.route(from, to);
                    Optional<RouteLeg> returning = graph.route(to, from);
                    assertEquals(outward.isPresent(), returning.isPresent());
                    if (!outward.isPresent()) {
                        continue;
                    }
                    List<WorldPoint> reversedPoints = new ArrayList<>(outward.get().points);
                    Collections.reverse(reversedPoints);
                    assertEquals(reversedPoints, returning.get().points);
                    assertEquals(outward.get().distance, returning.get().distance, 0);
                    SailingPathfinderTest.assertSailableHeadings(outward.get(), moves);
                }
            }
            assertFalse(graph.hasMissingRoutes());
        }
    }

    @Test
    public void changingBoatSizeRecalculatesCachedRoutes() {
        List<BoatSize> routedSizes = new ArrayList<>();
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
                    routedSizes.add(boatSize);
                    return Optional.of(new RouteLeg(null, null, 1, List.of(from, to)));
                })
                .detachedSnapshot(null);

        graph.route(Port.PORT_SARIM, Port.MUSA_POINT);
        assertEquals(List.of(BoatSize.SLOOP), routedSizes);

        assertTrue(graph.setBoatSize(BoatSize.RAFT));
        graph.route(Port.PORT_SARIM, Port.MUSA_POINT);
        assertEquals(List.of(BoatSize.SLOOP, BoatSize.RAFT), routedSizes);
    }

    @Test
    public void followingAnIntermediateHeadingUpdatesTheTimeBetweenWholeTilePositions() {
        WorldPoint destination = Port.MUSA_POINT.navigationLocation;
        WorldPoint start = new WorldPoint(destination.getX() - 22, destination.getY() - 10, 0);
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
            assertEquals(start, from);
            return Optional.of(new RouteLeg(null, null, Math.hypot(22, 10), List.of(start, destination), 8));
        });
        graph.setSpeed(3);
        PortGraph snapshot = graph.detachedSnapshot(start);
        snapshot.routeFromPosition(start, Port.MUSA_POINT);
        graph.mergeComputedRoutes(snapshot);
        RouteLeg original = graph.routeFromPosition(start, Port.MUSA_POINT).orElseThrow();
        WorldPoint midway = new WorldPoint(start.getX() + 5, start.getY() + 2, 0);
        RouteLeg remaining = graph.routeFromPosition(midway, Port.MUSA_POINT).orElseThrow();
        assertEquals(original.points, remaining.points);
        assertTrue(remaining.travelTicks() < original.travelTicks());

        WorldPoint next = new WorldPoint(start.getX() + 11, start.getY() + 5, 0);
        RouteLeg advanced = graph.routeFromPosition(next, Port.MUSA_POINT).orElseThrow();
        assertEquals(List.of(next, destination), advanced.points);
        assertEquals(original.travelTicks() - 4, advanced.travelTicks(), 0.00001);
        assertFalse(graph.hasMissingRoutes());
    }

    @Test
    public void smallSteeringDeviationsKeepTheCurrentRouteUntilTheBoatLeavesIt() {
        int[] searches = {0};
        WorldPoint end = Port.MUSA_POINT.navigationLocation;
        WorldPoint corner = new WorldPoint(end.getX(), end.getY() - 40, 0);
        WorldPoint start = new WorldPoint(corner.getX() - 60, corner.getY(), 0);
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
            searches[0]++;
            WorldPoint turn = new WorldPoint(to.getX(), from.getY(), 0);
            return Optional.of(
                    new RouteLeg(null, null, from.distanceTo(turn) + turn.distanceTo(to), List.of(from, turn, to)));
        });
        PortGraph initial = graph.detachedSnapshot(start);
        initial.routeFromPosition(start, Port.MUSA_POINT);
        graph.mergeComputedRoutes(initial);
        graph.routeFromPosition(start, Port.MUSA_POINT).orElseThrow();

        int[] offsets = {1, -1, 2, -2, 1, 0};
        for (int tick = 0; tick < offsets.length; tick++) {
            int progress = (tick + 1) * 4;
            WorldPoint boat = new WorldPoint(start.getX() + progress, start.getY() + offsets[tick], 0);
            RouteLeg remaining = graph.routeFromPosition(boat, Port.MUSA_POINT).orElseThrow();

            assertEquals(List.of(new WorldPoint(boat.getX(), start.getY(), 0), corner, end), remaining.points);
            assertEquals(100 - progress, remaining.distance, 0);
            assertFalse(graph.hasMissingRoutes());
        }
        assertEquals(1, searches[0]);

        WorldPoint away = new WorldPoint(start.getX() + 28, start.getY() + 10, 0);
        assertFalse(graph.routeFromPosition(away, Port.MUSA_POINT).isPresent());
        assertTrue(graph.hasMissingRoutes());
        PortGraph rerouted = graph.detachedSnapshot(away);
        RouteLeg newRoute = rerouted.routeFromPosition(away, Port.MUSA_POINT).orElseThrow();
        WorldPoint movedWhilePlanning = new WorldPoint(away.getX() + 4, away.getY() + 1, 0);
        assertFalse(graph.routeFromPosition(movedWhilePlanning, Port.MUSA_POINT).isPresent());
        graph.mergeComputedRoutes(rerouted);

        RouteLeg remaining =
                graph.routeFromPosition(movedWhilePlanning, Port.MUSA_POINT).orElseThrow();
        assertEquals(2, searches[0]);
        assertEquals(
                List.of(new WorldPoint(movedWhilePlanning.getX(), away.getY(), 0), newRoute.points.get(1), end),
                remaining.points);
        assertFalse(graph.hasMissingRoutes());
    }

    @Test
    public void movingAlongABentRouteCountsTheSegmentAfterTheNextWaypoint() {
        WorldPoint end = Port.ALDARIN.navigationLocation;
        WorldPoint corner = new WorldPoint(end.getX(), end.getY() - 160, 0);
        WorldPoint start = new WorldPoint(corner.getX() - 170, corner.getY(), 0);
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
                    assertEquals(start, from);
                    return Optional.of(new RouteLeg(null, null, 330, List.of(from, corner, to)));
                })
                .detachedSnapshot(start);
        assertEquals(330, graph.routeFromPosition(start, Port.ALDARIN).orElseThrow().distance, 0);

        for (int moved = 3; moved <= 4; moved++) {
            WorldPoint position = new WorldPoint(start.getX() + moved, start.getY(), 0);
            RouteLeg remaining = graph.routeFromPosition(position, Port.ALDARIN).orElseThrow();

            assertEquals(List.of(position, corner, end), remaining.points);
            assertEquals(330 - moved, remaining.distance, 0);
        }
    }

    @Test
    public void sailingAlongACachedPortRouteDoesNotStartAnotherSearch() {
        int[] searches = {0};
        WorldPoint destination = Port.MUSA_POINT.navigationLocation;
        WorldPoint approach = new WorldPoint(destination.getX() - 10, destination.getY(), 0);
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
                    searches[0]++;
                    return through(from, new WorldPoint(approach.getX(), from.getY(), 0), approach, to);
                })
                .detachedSnapshot(null);
        graph.route(Port.PORT_SARIM, Port.MUSA_POINT);

        WorldPoint position = new WorldPoint(destination.getX() - 5, destination.getY(), 0);
        WorldPoint nearby = new WorldPoint(position.getX(), position.getY() + 2, 0);
        RouteLeg reused = graph.detachedSnapshot(nearby)
                .routeFromPosition(nearby, Port.MUSA_POINT)
                .orElseThrow(AssertionError::new);
        assertEquals(1, searches[0]);
        assertEquals(List.of(position, destination), reused.points);

        RouteLeg remaining = graph.routeFromPosition(position, Port.MUSA_POINT).orElseThrow(AssertionError::new);

        assertEquals(1, searches[0]);
        assertEquals(List.of(position, destination), remaining.points);
        assertEquals(5, remaining.distance, 0);
    }

    @Test
    public void liveRoutesLeaveUncachedSearchesToTheBackgroundPlanner() {
        int[] searches = {0};
        PortGraph graph = new PortGraph((from, to, boatSize) -> {
            searches[0]++;
            return Optional.of(new RouteLeg(null, null, from.distanceTo(to), List.of(from, to)));
        });
        WorldPoint position = new WorldPoint(3000, 3100, 0);

        assertFalse(graph.route(Port.PORT_SARIM, Port.MUSA_POINT).isPresent());
        assertFalse(graph.routeFromPosition(position, Port.CATHERBY).isPresent());
        assertEquals(0, searches[0]);
        assertTrue(graph.hasMissingRoutes());

        PortGraph detached = graph.detachedSnapshot(position);
        detached.route(Port.PORT_SARIM, Port.MUSA_POINT);
        detached.routeFromPosition(position, Port.CATHERBY);
        graph.mergeComputedRoutes(detached);

        assertTrue(graph.route(Port.PORT_SARIM, Port.MUSA_POINT).isPresent());
        assertTrue(graph.routeFromPosition(position, Port.CATHERBY).isPresent());
        assertFalse(graph.hasMissingRoutes());

        PortGraph nextPlan = graph.detachedSnapshot(position);
        assertTrue(nextPlan.route(Port.PORT_SARIM, Port.MUSA_POINT).isPresent());
        assertTrue(nextPlan.routeFromPosition(position, Port.CATHERBY).isPresent());
        assertEquals(2, searches[0]);
    }
}
