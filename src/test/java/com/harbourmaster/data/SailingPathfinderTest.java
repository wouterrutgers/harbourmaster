package com.harbourmaster.data;

import static org.junit.Assert.*;

import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteLeg;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.runelite.api.IndexDataBase;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

public class SailingPathfinderTest {
    @Test
    public void dangerousCachedCrossingsAreReplannedUntilTheBoatsArmourPreventsDamage() {
        WorldPoint destination = Port.MUSA_POINT.navigationLocation;
        WorldPoint start = point(destination.getX() + 56, destination.getY());
        int creatureX = destination.getX() + 28;
        int creatureY = destination.getY() + 17;
        int minX = destination.getX() - 12;
        int maxX = start.getX() + 12;
        int minY = creatureY - 36;
        int maxY = creatureY + 36;
        Map<Integer, byte[]> regions = new HashMap<>();
        for (int x = minX >> 6; x <= maxX >> 6; x++) {
            for (int y = minY >> 6; y <= maxY >> 6; y++) {
                regions.put(x * 256 + y, terrain(x, y, minX, maxX, minY, maxY, Set.of()));
            }
        }
        PortGraph graph = new PortGraph(pathfinder(minX, maxX, minY, maxY, regions));
        List<WorldPoint> crossing = List.of(
                Port.PORT_SARIM.navigationLocation,
                point(Port.PORT_SARIM.navigationLocation.getX(), destination.getY()),
                destination);
        graph.loadRoutes(
                BoatSize.SLOOP,
                Map.of(
                        PortGraph.routeKey(Port.PORT_SARIM, Port.MUSA_POINT),
                        Optional.of(
                                new RouteLeg(Port.PORT_SARIM, Port.MUSA_POINT, measuredDistance(crossing), crossing))),
                Map.of());
        assertEquals(56, graph.routeFromPosition(start, Port.MUSA_POINT).orElseThrow().distance, 0);

        SailingDangers dangers = new SailingDangers(List.of(new SailingDangers.Danger(7, creatureX, creatureY)));
        graph.setDangerAvoidance(dangers, 0);
        assertTrue(graph.routeFromPosition(start, Port.MUSA_POINT).isEmpty());
        PortGraph computed = graph.detachedSnapshot(start);
        RouteLeg detour = computed.routeFromPosition(start, Port.MUSA_POINT).orElseThrow();
        graph.mergeComputedRoutes(computed);
        assertTrue(detour.distance > 56);
        Rectangle2D clearance = new Rectangle2D.Double(creatureX - 17.5, creatureY - 17.5, 35, 35);
        for (int index = 1; index < detour.points.size(); index++) {
            WorldPoint from = detour.points.get(index - 1);
            WorldPoint to = detour.points.get(index);
            assertFalse(clearance.intersectsLine(from.getX(), from.getY(), to.getX(), to.getY()));
        }

        graph.setDangerAvoidance(dangers, 7);
        assertEquals(56, graph.routeFromPosition(start, Port.MUSA_POINT).orElseThrow().distance, 0);
        assertEquals(
                detour.distance,
                computed.routeFromPosition(start, Port.MUSA_POINT).orElseThrow().distance,
                0);

        graph.setDangerAvoidance(dangers, 0);
        assertTrue(graph.routeFromPosition(start, Port.MUSA_POINT).isEmpty());
        graph.setDangerAvoidance(dangers, -1);
        assertEquals(56, graph.routeFromPosition(start, Port.MUSA_POINT).orElseThrow().distance, 0);
    }

    @Test
    public void portalApproachRetainsItsRequiredHeading() {
        SailingPathfinder pathfinder = pathfinder(0, 63, 0, 63, Map.of(0, terrain(0, 0, 0, 63, 0, 63, Set.of())));
        RouteLeg route = pathfinder
                .route(point(10, 30), point(40, 30), BoatSize.SKIFF, -1, 12)
                .orElseThrow(AssertionError::new);
        WorldPoint previous = route.points.get(route.points.size() - 2);
        assertEquals(40, previous.getX());
        assertTrue(previous.getY() > 30);
    }

    @Test(timeout = 5000)
    public void sailingRouteFindsTheDetourAroundALongPeninsula() {
        Set<Long> land = new HashSet<>();
        for (int x = 380; x <= 600; x++) {
            for (int y = 100; y <= 1023; y++) {
                land.add(tile(x, y));
            }
        }
        Map<Integer, byte[]> regions = new HashMap<>();
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                regions.put(x * 256 + y, terrain(x, y, 0, 1023, 0, 1023, land));
            }
        }
        WorldPoint from = point(800, 900);
        WorldPoint to = point(200, 900);

        RouteLeg route = pathfinder(0, 1023, 0, 1023, regions)
                .route(from, to, BoatSize.SKIFF)
                .orElseThrow(AssertionError::new);

        assertEquals(from, route.points.get(0));
        assertEquals(to, route.points.get(route.points.size() - 1));
        assertTrue(route.points.stream().anyMatch(point -> point.getY() < 100));
    }

    @Test
    public void sailingSearchFindsEarlierTurningPointsAroundAnIsland() {
        Set<Long> land = new HashSet<>();
        for (int x = 25; x <= 35; x++) {
            for (int y = 25; y <= 35; y++) {
                land.add(tile(x, y));
            }
        }
        SailingPathfinder pathfinder = pathfinder(0, 63, 0, 63, Map.of(0, terrain(0, 0, 0, 63, 0, 63, land)));
        List<WorldPoint> points = List.of(point(10, 30), point(10, 45), point(50, 45), point(50, 30));
        RouteLeg original = new RouteLeg(null, null, measuredDistance(points), points);

        RouteLeg refined =
                pathfinder.route(points.get(0), points.get(3), BoatSize.RAFT).orElseThrow();

        assertEquals(points.get(0), refined.points.get(0));
        assertEquals(points.get(points.size() - 1), refined.points.get(refined.points.size() - 1));
        assertTrue(refined.distance < original.distance - 8);
        assertTrue(refined.points.stream().anyMatch(point -> !points.contains(point)));
        assertEquals(measuredDistance(refined.points), refined.distance, 0.00001);
        assertSailableHeadings(refined, new SailingMoves(SailingMoves.DEFAULT_SPEED));
    }

    @Test
    public void openWaterUsesLongCompassHeadingsWithOneTurn() {
        SailingPathfinder pathfinder = pathfinder(0, 63, 0, 63, Map.of(0, terrain(0, 0, 0, 63, 0, 63, Set.of())));
        WorldPoint from = point(10, 12);
        WorldPoint to = point(47, 33);

        RouteLeg route = pathfinder.route(from, to, BoatSize.SLOOP).orElseThrow(AssertionError::new);

        assertEquals(from, route.points.get(0));
        assertEquals(to, route.points.get(route.points.size() - 1));
        assertEquals(3, route.points.size());
        assertEquals(4 * Math.hypot(7, 3) + 9 * Math.sqrt(2), route.distance, 0.00001);
        assertEquals(22, route.travelTicks(), 0);
        assertSailableHeadings(route, new SailingMoves(SailingMoves.DEFAULT_SPEED));
    }

    @Test
    public void sloopCannotSwingItsBowThroughTheBanksOfIntersectingChannels() {
        Set<Long> land = new HashSet<>();
        for (int x = 0; x <= 40; x++) {
            for (int y = 0; y <= 40; y++) {
                if (Math.abs(x - 20) > 1 && Math.abs(y - 20) > 1) {
                    land.add(tile(x, y));
                }
            }
        }
        SailingPathfinder pathfinder = pathfinder(0, 40, 0, 40, Map.of(0, terrain(0, 0, 0, 40, 0, 40, land)))
                .withSpeed(3);
        WorldPoint crossing = point(20, 20);
        WorldPoint start = point(10, 20);
        WorldPoint end = point(20, 30);

        // Each straight run takes three full speed ticks and one slow tick.
        assertEquals(
                4,
                pathfinder.route(start, crossing, BoatSize.SLOOP).orElseThrow().travelTicks(),
                0);
        assertEquals(
                4, pathfinder.route(crossing, end, BoatSize.SLOOP).orElseThrow().travelTicks(), 0);
        assertTrue(pathfinder.route(start, end, BoatSize.SLOOP).isEmpty());
    }

    @Test
    public void straightCrossingCannotClipLandBesideItsCenterLine() {
        SailingPathfinder pathfinder =
                pathfinder(0, 63, 0, 63, Map.of(0, terrain(0, 0, 0, 63, 0, 63, Set.of(tile(28, 29)))));
        WorldPoint from = point(10, 10);
        WorldPoint to = point(50, 50);

        RouteLeg route = pathfinder.route(from, to, BoatSize.SLOOP).orElseThrow(AssertionError::new);

        assertTrue(route.points.size() > 2);
        assertTrue(route.distance > Math.hypot(40, 40));
    }

    @Test
    public void routeStaysOnWaterAndGoesAroundLand() {
        Set<Long> land = Set.of(tile(12, 8), tile(12, 9), tile(12, 10), tile(12, 11), tile(12, 12));
        SailingPathfinder pathfinder = pathfinder(0, 24, 0, 20, Map.of(0, terrain(0, 0, 0, 24, 0, 20, land)));
        WorldPoint from = point(8, 10);
        WorldPoint to = point(16, 10);
        RouteLeg route = pathfinder.route(from, to, BoatSize.RAFT).orElseThrow(AssertionError::new);

        assertEquals(from, route.points.get(0));
        assertEquals(to, route.points.get(route.points.size() - 1));
        assertTrue(route.distance > 8);
        assertTrue(route.distance < 12);
        assertTrue(route.points.stream().anyMatch(point -> point.getY() != 10));
        assertEquals(route.distance, measuredDistance(route.points), 0.00001);
    }

    @Test
    public void cancelledTerrainWaitReleasesTheWorkerForTheNextPlan() throws Exception {
        LinkedBlockingQueue<BooleanSupplier> clientThreadCalls = new LinkedBlockingQueue<>();
        SailingPathfinder pathfinder = new SailingPathfinder(
                new MemoryIndex(Map.of(0, terrain(0, 0, 0, 24, 0, 20, Set.of()))),
                0,
                24,
                0,
                20,
                callback -> clientThreadCalls.add(callback));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            Future<?> obsolete = worker.submit(() -> {
                try {
                    pathfinder.route(point(8, 10), point(16, 10), BoatSize.RAFT);
                } catch (Throwable exception) {
                    failure.set(exception);
                }
            });
            BooleanSupplier loading = clientThreadCalls.poll(5, TimeUnit.SECONDS);
            assertNotNull(loading);
            obsolete.cancel(true);
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            assertTrue(failure.get() instanceof CancellationException);

            assertTrue(loading.getAsBoolean());
            assertTrue(worker.submit(() -> pathfinder.route(point(8, 10), point(16, 10), BoatSize.RAFT))
                    .get(5, TimeUnit.SECONDS)
                    .isPresent());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void backgroundSearchLoadsTerrainThroughTheClientThreadInvoker() throws InterruptedException {
        AtomicReference<Thread> indexThread = new AtomicReference<>();
        LinkedBlockingQueue<BooleanSupplier> clientThreadCalls = new LinkedBlockingQueue<>();
        Map<Integer, byte[]> regions = new HashMap<>();
        regions.put(0, null);
        SailingPathfinder pathfinder = new SailingPathfinder(
                new MemoryIndex(regions, indexThread), 0, 24, 0, 20, callback -> clientThreadCalls.add(callback));
        AtomicReference<RouteLeg> route = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                route.set(pathfinder
                        .route(point(8, 10), point(16, 10), BoatSize.RAFT)
                        .orElseThrow(AssertionError::new));
            } catch (Throwable exception) {
                failure.set(exception);
            }
        });

        worker.start();
        BooleanSupplier loading = clientThreadCalls.poll(5, TimeUnit.SECONDS);
        assertNotNull(loading);
        assertFalse(loading.getAsBoolean());
        regions.put(0, terrain(0, 0, 0, 24, 0, 20, Set.of()));
        clientThreadCalls.add(loading);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (worker.isAlive() && System.nanoTime() < deadline) {
            BooleanSupplier callback = clientThreadCalls.poll(10, TimeUnit.MILLISECONDS);
            if (callback != null && !callback.getAsBoolean()) {
                clientThreadCalls.add(callback);
            }
        }
        worker.join(1000);

        assertFalse(worker.isAlive());
        assertNull(failure.get());
        assertTrue(route.get().distance > 0);
        assertEquals(Thread.currentThread(), indexThread.get());
    }

    @Test(timeout = 5000)
    public void backgroundSearchLoadsCachedTerrainWithoutWaitingForEveryRegionInSeparateFrames()
            throws InterruptedException, ExecutionException {
        AtomicReference<Thread> indexThread = new AtomicReference<>();
        LinkedBlockingQueue<BooleanSupplier> clientThreadCalls = new LinkedBlockingQueue<>();
        Map<Integer, byte[]> regions = new HashMap<>();
        byte[] water = terrain(0, 0, 0, 1023, 0, 1023, Set.of());
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                regions.put(x * 256 + y, water);
            }
        }
        SailingPathfinder pathfinder = new SailingPathfinder(
                new MemoryIndex(regions, indexThread), 0, 1023, 0, 1023, callback -> clientThreadCalls.add(callback));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<Optional<RouteLeg>> route =
                    worker.submit(() -> pathfinder.route(point(10, 10), point(1000, 500), BoatSize.SKIFF));
            while (!route.isDone()) {
                Thread.sleep(20);
                List<BooleanSupplier> frame = new ArrayList<>();
                clientThreadCalls.drainTo(frame);
                for (BooleanSupplier callback : frame) {
                    assertTrue(callback.getAsBoolean());
                }
            }
            assertTrue(route.get().isPresent());
            assertEquals(Thread.currentThread(), indexThread.get());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void routeLoadsWaterAcrossCacheRegionBoundaries() {
        Map<Integer, byte[]> regions = new HashMap<>();
        regions.put(0, terrain(0, 0, 60, 63, 8, 12, Set.of()));
        regions.put(256, terrain(1, 0, 64, 67, 8, 12, Set.of()));
        SailingPathfinder pathfinder = pathfinder(60, 67, 8, 12, regions);
        RouteLeg route =
                pathfinder.route(point(62, 10), point(66, 10), BoatSize.RAFT).orElseThrow(AssertionError::new);

        assertEquals(4, route.distance, 0);
        assertEquals(point(62, 10), route.points.get(0));
        assertEquals(point(66, 10), route.points.get(route.points.size() - 1));
    }

    @Test
    public void routeIsUnavailableWhenLandSeparatesTheWater() {
        Set<Long> land = Set.of(
                tile(12, 0),
                tile(12, 1),
                tile(12, 2),
                tile(12, 3),
                tile(12, 4),
                tile(12, 5),
                tile(12, 6),
                tile(12, 7),
                tile(12, 8),
                tile(12, 9),
                tile(12, 10),
                tile(12, 11),
                tile(12, 12),
                tile(12, 13),
                tile(12, 14),
                tile(12, 15),
                tile(12, 16),
                tile(12, 17),
                tile(12, 18),
                tile(12, 19),
                tile(12, 20));
        SailingPathfinder pathfinder = pathfinder(0, 24, 0, 20, Map.of(0, terrain(0, 0, 0, 24, 0, 20, land)));

        assertFalse(pathfinder.route(point(8, 10), point(16, 10), BoatSize.RAFT).isPresent());
    }

    @Test
    public void largeBoatCannotPassThroughAWaterChannelThatFitsARaft() {
        Set<Long> land = new HashSet<>();
        for (int y = 0; y <= 20; y++) {
            if (y != 10) {
                land.add(tile(15, y));
            }
        }
        SailingPathfinder pathfinder = pathfinder(0, 30, 0, 20, Map.of(0, terrain(0, 0, 0, 30, 0, 20, land)));
        WorldPoint from = point(8, 10);
        WorldPoint to = point(22, 10);

        assertTrue(pathfinder.route(from, to, BoatSize.RAFT).isPresent());
        assertFalse(pathfinder.route(from, to, BoatSize.SLOOP).isPresent());
    }

    @Test
    public void routeCannotCrossBlockedWaterRaisedDocksOrPartialShoreTiles() {
        Map<Long, Integer> attributes = new HashMap<>();
        Set<Long> docks = new HashSet<>();
        for (int y = 0; y <= 20; y++) {
            if (y < 7) {
                attributes.put(tile(12, y), 50);
            } else if (y < 14) {
                docks.add(tile(12, y));
            } else {
                attributes.put(tile(12, y), 6);
            }
        }
        byte[] terrain = terrain(0, 0, 0, 24, 0, 20, Set.of(), attributes, docks);
        SailingPathfinder pathfinder = pathfinder(0, 24, 0, 20, Map.of(0, terrain));

        assertFalse(pathfinder.route(point(8, 10), point(16, 10), BoatSize.RAFT).isPresent());
    }

    @Test
    public void routeCannotFinishOnABlockedTile() {
        SailingPathfinder pathfinder =
                pathfinder(0, 24, 0, 20, Map.of(0, terrain(0, 0, 0, 24, 0, 20, Set.of(tile(16, 10)))));

        assertFalse(pathfinder.route(point(8, 10), point(16, 10), BoatSize.RAFT).isPresent());
    }

    @Test
    public void routeAvoidsObjectFootprintsOnOtherwiseOpenWater() {
        BitSet blocked = new BitSet(4096);
        blocked.set(12 * 64 + 9, 12 * 64 + 12);
        blocked.set(13 * 64 + 9, 13 * 64 + 12);
        int region = 33 * 256 + 53;
        SailingPathfinder pathfinder = new SailingPathfinder(
                new MemoryIndex(Map.of(region, terrain(33, 53, 2112, 2136, 3392, 3412, Set.of()))),
                1,
                new SailingObstacles(Map.of(region, blocked)));

        RouteLeg route = pathfinder
                .route(point(2120, 3402), point(2128, 3402), BoatSize.RAFT)
                .orElseThrow(AssertionError::new);

        assertTrue(route.distance > 8);
    }

    private static SailingPathfinder pathfinder(int minX, int maxX, int minY, int maxY, Map<Integer, byte[]> regions) {
        return new SailingPathfinder(new MemoryIndex(regions), minX, maxX, minY, maxY);
    }

    static void assertSailableHeadings(RouteLeg route, SailingMoves moves) {
        for (int index = 1; index < route.points.size(); index++) {
            int horizontal =
                    route.points.get(index).getX() - route.points.get(index - 1).getX();
            int vertical =
                    route.points.get(index).getY() - route.points.get(index - 1).getY();
            assertTrue(moves.moves.stream()
                    .anyMatch(move -> horizontal * move.dy == vertical * move.dx
                            && (move.dx == 0 || horizontal % move.dx == 0)
                            && (move.dy == 0 || vertical % move.dy == 0)));
        }
    }

    private static byte[] terrain(int regionX, int regionY, int minX, int maxX, int minY, int maxY, Set<Long> land) {
        return terrain(regionX, regionY, minX, maxX, minY, maxY, land, Map.of(), Set.of());
    }

    private static byte[] terrain(
            int regionX,
            int regionY,
            int minX,
            int maxX,
            int minY,
            int maxY,
            Set<Long> land,
            Map<Long, Integer> attributes,
            Set<Long> docks) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream output = new DataOutputStream(bytes);
            for (int plane = 0; plane < 4; plane++) {
                for (int x = 0; x < 64; x++) {
                    for (int y = 0; y < 64; y++) {
                        int worldX = regionX * 64 + x;
                        int worldY = regionY * 64 + y;
                        boolean water = plane == 0
                                && worldX >= minX
                                && worldX <= maxX
                                && worldY >= minY
                                && worldY <= maxY
                                && !land.contains(tile(worldX, worldY));
                        if (water) {
                            output.writeShort(2);
                            output.writeShort(454);
                        }
                        Integer attribute = attributes.get(tile(worldX, worldY));
                        if (plane == 0 && attribute != null) {
                            output.writeShort(attribute);
                            if (attribute <= 49) {
                                output.writeShort(454);
                            }
                        }
                        if (plane == 1 && docks.contains(tile(worldX, worldY))) {
                            output.writeShort(51);
                        }
                        output.writeShort(0);
                    }
                }
            }
            output.flush();
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new AssertionError(exception);
        }
    }

    private static long tile(int x, int y) {
        return (long) x << 32 | y & 0xffffffffL;
    }

    private static WorldPoint point(int x, int y) {
        return new WorldPoint(x, y, 0);
    }

    private static double measuredDistance(List<WorldPoint> points) {
        double distance = 0;
        for (int index = 1; index < points.size(); index++) {
            WorldPoint from = points.get(index - 1);
            WorldPoint to = points.get(index);
            distance += Math.hypot(to.getX() - from.getX(), to.getY() - from.getY());
        }
        return distance;
    }

    private static final class MemoryIndex implements IndexDataBase {
        private final Map<Integer, byte[]> regions;
        private final AtomicReference<Thread> indexThread;

        private MemoryIndex(Map<Integer, byte[]> regions) {
            this(regions, null);
        }

        private MemoryIndex(Map<Integer, byte[]> regions, AtomicReference<Thread> indexThread) {
            this.regions = regions;
            this.indexThread = indexThread;
        }

        @Override
        public boolean isOverlayOutdated() {
            return false;
        }

        @Override
        public int[] getFileIds(int archiveId) {
            return regions.containsKey(archiveId) ? new int[] {0} : new int[0];
        }

        @Override
        public byte[] loadData(int archiveID, int fileID) {
            if (indexThread != null) {
                indexThread.set(Thread.currentThread());
            }
            return fileID == 0 ? regions.get(archiveID) : null;
        }
    }
}
