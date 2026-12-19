package com.harbourmaster.data;

import com.harbourmaster.data.SailingMasks.Offset;
import com.harbourmaster.data.SailingMoves.Move;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteLeg;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.runelite.api.IndexDataBase;
import net.runelite.api.coords.WorldPoint;

public final class SailingPathfinder implements SailingRouter {
    public static final int MAP_INDEX_ID = 5;

    private static final int REGION_LENGTH = 64;
    private static final int REGION_TILE_COUNT = REGION_LENGTH * REGION_LENGTH;
    private static final int BOUNDS_MARGIN = 256;
    private static final int DIRECTION_COUNT = SailingMoves.HEADINGS;
    private static final int HEADING_STATES = DIRECTION_COUNT + 1;
    private static final int INITIAL_HEADING = DIRECTION_COUNT;
    private static final double LIVE_HEURISTIC_WEIGHT = 1.15;
    private static final Set<Integer> WATER_OVERLAYS =
            Set.of(442, 445, 448, 451, 454, 457, 460, 463, 466, 469, 565, 568, 571, 574, 577);
    private static final Offset[][] TURNS = turnMasks();

    private final SailingMoves moves;
    private final IndexDataBase mapIndex;
    private final SailingObstacles obstacles;
    private final int minX;
    private final int maxX;
    private final int minY;
    private final int maxY;
    private final int height;
    private final double heuristicWeight;
    private WorldPoint preparedDestination;
    private int[] destinationDistances;
    private BoatSize preparedBoatSize;
    private int[] preparedMoves;
    private BitSet[] preparedTurns;
    private final AtomicReferenceArray<CompletableFuture<BitSet>> waterByRegion;
    private final Consumer<BooleanSupplier> clientThreadInvoker;
    private final Thread clientThreadOwner;
    private final SailingDangers dangers;
    private final int damageReduction;

    public SailingPathfinder(IndexDataBase mapIndex, Consumer<BooleanSupplier> clientThreadInvoker) {
        this(mapIndex, clientThreadInvoker, LIVE_HEURISTIC_WEIGHT, SailingObstacles.load());
    }

    public SailingPathfinder(IndexDataBase mapIndex, double heuristicWeight, SailingObstacles obstacles) {
        this(mapIndex, BooleanSupplier::getAsBoolean, heuristicWeight, obstacles);
    }

    private SailingPathfinder(
            IndexDataBase mapIndex,
            Consumer<BooleanSupplier> clientThreadInvoker,
            double heuristicWeight,
            SailingObstacles obstacles) {
        this(
                mapIndex,
                minimumPortCoordinate(true) - BOUNDS_MARGIN,
                maximumPortCoordinate(true) + BOUNDS_MARGIN,
                minimumPortCoordinate(false) - BOUNDS_MARGIN,
                maximumPortCoordinate(false) + BOUNDS_MARGIN,
                clientThreadInvoker,
                heuristicWeight,
                obstacles);
    }

    SailingPathfinder(IndexDataBase mapIndex, int minX, int maxX, int minY, int maxY) {
        this(mapIndex, minX, maxX, minY, maxY, BooleanSupplier::getAsBoolean);
    }

    SailingPathfinder(
            IndexDataBase mapIndex,
            int minX,
            int maxX,
            int minY,
            int maxY,
            Consumer<BooleanSupplier> clientThreadInvoker) {
        this(
                mapIndex,
                minX,
                maxX,
                minY,
                maxY,
                clientThreadInvoker,
                LIVE_HEURISTIC_WEIGHT,
                new SailingObstacles(Map.of()));
    }

    private SailingPathfinder(
            IndexDataBase mapIndex,
            int minX,
            int maxX,
            int minY,
            int maxY,
            Consumer<BooleanSupplier> clientThreadInvoker,
            double heuristicWeight,
            SailingObstacles obstacles) {
        this.mapIndex = mapIndex;
        this.obstacles = obstacles;
        this.minX = minX;
        this.maxX = maxX;
        this.minY = minY;
        this.maxY = maxY;
        this.height = maxY - minY + 1;
        this.clientThreadInvoker = clientThreadInvoker;
        this.clientThreadOwner = Thread.currentThread();
        this.heuristicWeight = heuristicWeight;
        this.waterByRegion = new AtomicReferenceArray<>(1 << 16);
        this.moves = new SailingMoves(SailingMoves.DEFAULT_SPEED);
        this.dangers = null;
        this.damageReduction = -1;
    }

    private SailingPathfinder(
            SailingPathfinder original, SailingDangers dangers, int damageReduction, SailingMoves moves) {
        this.moves = moves;
        this.mapIndex = original.mapIndex;
        this.obstacles = original.obstacles;
        this.minX = original.minX;
        this.maxX = original.maxX;
        this.minY = original.minY;
        this.maxY = original.maxY;
        this.height = original.height;
        this.heuristicWeight = original.heuristicWeight;
        this.clientThreadInvoker = original.clientThreadInvoker;
        this.clientThreadOwner = original.clientThreadOwner;
        this.waterByRegion = original.waterByRegion;
        this.dangers = dangers;
        this.damageReduction = damageReduction;
    }

    @Override
    public SailingPathfinder avoidingDanger(SailingDangers dangers, int damageReduction) {
        return new SailingPathfinder(this, dangers, damageReduction, moves);
    }

    @Override
    public SailingPathfinder withSpeed(double speed) {
        return new SailingPathfinder(this, dangers, damageReduction, new SailingMoves(speed));
    }

    @Override
    public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize boatSize) {
        return route(from, to, boatSize, -1, -1);
    }

    public SailingSearch search(WorldPoint from, WorldPoint to, BoatSize boatSize) {
        return search(from, to, boatSize, INITIAL_HEADING, INITIAL_HEADING);
    }

    @Override
    public Optional<RouteLeg> route(WorldPoint from, WorldPoint to, BoatSize boatSize, int departure, int arrival) {
        SailingSearch search = search(
                from,
                to,
                boatSize,
                departure < 0 ? INITIAL_HEADING : departure,
                arrival < 0 ? INITIAL_HEADING : arrival);
        while (!search.advance(Integer.MAX_VALUE)) {
            // Terrain loads are dispatched to the client thread.
        }
        return search.result();
    }

    private SailingSearch search(WorldPoint from, WorldPoint to, BoatSize boatSize, int departure, int arrival) {
        if (from.getPlane() != 0
                || to.getPlane() != 0
                || !insideBounds(from.getX(), from.getY())
                || !insideBounds(to.getX(), to.getY())) {
            return new CompletedSearch(Optional.empty());
        }
        if (preparedBoatSize != boatSize || !to.equals(preparedDestination)) {
            prepareDestination(to, boatSize);
        }

        int start = key(from.getX(), from.getY());
        int destination = key(to.getX(), to.getY());
        return new PathSearch(from, to, boatSize, start, destination, departure, arrival);
    }

    public void prepareDestination(WorldPoint destination, BoatSize boatSize) {
        if (preparedBoatSize != boatSize) {
            prepareMoves(boatSize);
        }
        // Reverse shortest times without turning costs give a lower bound for each heading.
        // Moves take at most four ticks, so five rotating buckets suffice for Dijkstra's queue.
        int[] times = new int[preparedMoves.length];
        Arrays.fill(times, Integer.MAX_VALUE);
        List<ArrayDeque<Integer>> buckets = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            buckets.add(new ArrayDeque<>());
        }
        int target = key(destination.getX(), destination.getY());
        times[target] = 0;
        buckets.get(0).add(target);
        int[] offsets = moves.moves.stream()
                .mapToInt(move -> move.dx * height + move.dy)
                .toArray();
        int[] ticks = moves.moves.stream().mapToInt(move -> move.ticks).toArray();
        int pending = 1;
        for (int time = 0; pending > 0; time++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException("Sailing search cancelled");
            }
            ArrayDeque<Integer> bucket = buckets.get(time % buckets.size());
            while (!bucket.isEmpty()) {
                int tile = bucket.remove();
                pending--;
                if (times[tile] != time) {
                    continue;
                }
                // The centred hull sweeps the same area on the opposite heading in reverse.
                for (int bits = preparedMoves[tile]; bits != 0; bits &= bits - 1) {
                    int move = Integer.numberOfTrailingZeros(bits);
                    int next = tile + offsets[move];
                    int candidate = time + ticks[move];
                    if (candidate < times[next]) {
                        times[next] = candidate;
                        buckets.get(candidate % buckets.size()).add(next);
                        pending++;
                    }
                }
            }
        }
        preparedDestination = destination;
        destinationDistances = times;
    }

    private void prepareMoves(BoatSize boatSize) {
        // Queue the map together instead of waiting for a client frame per region.
        for (int regionX = minX >> 6; regionX <= maxX >> 6; regionX++) {
            for (int regionY = minY >> 6; regionY <= maxY >> 6; regionY++) {
                requestRegion(regionX * 256 + regionY);
            }
        }
        int tileCount = (maxX - minX + 1) * height;
        BitSet water = new BitSet(tileCount);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                if (navigable(x, y)) {
                    water.set(key(x, y));
                }
            }
        }
        long[] terrain = Arrays.copyOf(water.toLongArray(), (tileCount + 63) / 64);
        int[] allowedMoves = new int[tileCount];
        // Each tile has one bit per heading at full and reduced speed.
        for (int i = 0; i < moves.moves.size(); i++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException("Sailing search cancelled");
            }
            Move move = moves.moves.get(i);
            BitSet clear = clearTiles(terrain, tileCount, SailingMasks.move(boatSize, move.heading, move.dx, move.dy));
            for (int tile = clear.nextSetBit(0); tile >= 0; tile = clear.nextSetBit(tile + 1)) {
                allowedMoves[tile] |= 1 << i;
            }
        }
        preparedTurns = new BitSet[DIRECTION_COUNT / 2];
        for (int heading = 0; heading < preparedTurns.length; heading++) {
            preparedTurns[heading] =
                    clearTiles(terrain, tileCount, TURNS[boatSize.ordinal() * preparedTurns.length + heading]);
        }
        preparedMoves = allowedMoves;
        preparedBoatSize = boatSize;
        preparedDestination = null;
    }

    private BitSet clearTiles(long[] terrain, int tileCount, Offset[] mask) {
        long[] allowed = new long[terrain.length];
        Arrays.fill(allowed, -1L);
        int minimumHorizontal = 0;
        int maximumHorizontal = 0;
        int minimumVertical = 0;
        int maximumVertical = 0;
        // Intersect the water map shifted by each tile covered during a move.
        for (Offset offset : mask) {
            int shift = offset.horizontal * height + offset.vertical;
            int words = Math.floorDiv(shift, 64);
            int bits = Math.floorMod(shift, 64);
            for (int index = 0; index < allowed.length; index++) {
                int source = index + words;
                long tiles = source >= 0 && source < terrain.length ? terrain[source] >>> bits : 0;
                if (bits != 0 && source + 1 >= 0 && source + 1 < terrain.length) {
                    tiles |= terrain[source + 1] << (64 - bits);
                }
                allowed[index] &= tiles;
            }
            minimumHorizontal = Math.min(minimumHorizontal, offset.horizontal);
            maximumHorizontal = Math.max(maximumHorizontal, offset.horizontal);
            minimumVertical = Math.min(minimumVertical, offset.vertical);
            maximumVertical = Math.max(maximumVertical, offset.vertical);
        }
        if (maximumHorizontal - minimumHorizontal > maxX - minX || maximumVertical - minimumVertical >= height) {
            return new BitSet();
        }
        BitSet moves = BitSet.valueOf(allowed);
        moves.clear(tileCount, terrain.length * 64);
        moves.clear(0, -minimumHorizontal * height);
        moves.clear(tileCount - maximumHorizontal * height, tileCount);
        for (int x = minX; x <= maxX; x++) {
            int column = key(x, minY);
            moves.clear(column, column - minimumVertical);
            moves.clear(column + height - maximumVertical, column + height);
        }
        return moves;
    }

    public static boolean includesRegion(int regionId) {
        int x = regionId >> 8;
        int y = regionId & 255;
        return x >= (minimumPortCoordinate(true) - BOUNDS_MARGIN) >> 6
                && x <= (maximumPortCoordinate(true) + BOUNDS_MARGIN) >> 6
                && y >= (minimumPortCoordinate(false) - BOUNDS_MARGIN) >> 6
                && y <= (maximumPortCoordinate(false) + BOUNDS_MARGIN) >> 6;
    }

    public static int prepareMasks() {
        return TURNS.length;
    }

    private boolean turnFits(int tile, int previous, int next) {
        if (previous == INITIAL_HEADING || previous == next) {
            return true;
        }
        int steps = (next - previous + DIRECTION_COUNT) % DIRECTION_COUNT;
        if (steps > DIRECTION_COUNT / 2) {
            return turnFits(tile, next, previous);
        }
        for (int i = 0; i < steps; i++) {
            if (!preparedTurns[(previous + i) % preparedTurns.length].get(tile)) {
                return false;
            }
        }
        return true;
    }

    private List<Integer> path(Visit destination) {
        List<Integer> path = new ArrayList<>();
        for (Visit visit = destination; visit != null; visit = visit.previous) {
            path.add(tile(visit.state));
        }
        Collections.reverse(path);
        return path;
    }

    private List<WorldPoint> compressPath(List<Integer> path) {
        List<WorldPoint> points = new ArrayList<>();
        points.add(point(path.get(0)));
        if (path.size() == 1) {
            return points;
        }

        int previousHorizontal = x(path.get(1)) - x(path.get(0));
        int previousVertical = y(path.get(1)) - y(path.get(0));
        for (int index = 2; index < path.size(); index++) {
            int horizontal = x(path.get(index)) - x(path.get(index - 1));
            int vertical = y(path.get(index)) - y(path.get(index - 1));
            if (horizontal != previousHorizontal || vertical != previousVertical) {
                points.add(point(path.get(index - 1)));
                previousHorizontal = horizontal;
                previousVertical = vertical;
            }
        }
        points.add(point(path.get(path.size() - 1)));
        return points;
    }

    private static double distance(WorldPoint from, WorldPoint to) {
        return Math.hypot(to.getX() - from.getX(), to.getY() - from.getY());
    }

    private boolean navigable(int x, int y) {
        if (!insideBounds(x, y) || damageReduction >= 0 && dangers.blocks(x, y, damageReduction)) {
            return false;
        }
        int regionId = (x >> 6) * 256 + (y >> 6);
        int localTile = (x & 63) * REGION_LENGTH + (y & 63);
        BitSet water = region(regionId);
        return water != null && water.get(localTile);
    }

    private CompletableFuture<BitSet> requestRegion(int regionId) {
        CompletableFuture<BitSet> loaded = waterByRegion.get(regionId);
        if (loaded == null) {
            CompletableFuture<BitSet> requested = new CompletableFuture<>();
            if (waterByRegion.compareAndSet(regionId, null, requested)) {
                clientThreadInvoker.accept(() -> loadRegion(regionId, requested));
            }
            loaded = waterByRegion.get(regionId);
        }
        return loaded;
    }

    private BitSet region(int regionId) {
        CompletableFuture<BitSet> loaded = requestRegion(regionId);
        if (Thread.currentThread() == clientThreadOwner && !loadRegion(regionId, loaded)) {
            return null;
        }
        try {
            return loaded.get();
        } catch (InterruptedException exception) {
            throw new CancellationException("Sailing search cancelled");
        } catch (ExecutionException exception) {
            throw new IllegalStateException("Unable to load sailing terrain region " + regionId, exception.getCause());
        }
    }

    private boolean loadRegion(int regionId, CompletableFuture<BitSet> loaded) {
        if (loaded.isDone()) {
            return true;
        }
        try {
            BitSet water = loadRegion(regionId);
            if (water == null) {
                return false;
            }
            loaded.complete(water);
        } catch (RuntimeException exception) {
            loaded.completeExceptionally(exception);
        }
        return true;
    }

    private BitSet loadRegion(int regionId) {
        if (Thread.currentThread() != clientThreadOwner) {
            throw new IllegalStateException("Sailing terrain must be loaded on the client thread");
        }
        BitSet water = new BitSet(REGION_TILE_COUNT);
        int[] files = mapIndex.getFileIds(regionId);
        if (files == null || files.length == 0) {
            return water;
        }
        byte[] terrain = mapIndex.loadData(regionId, 0);
        if (terrain == null) {
            return null;
        }

        int position = 0;
        for (int plane = 0; plane < 4; plane++) {
            for (int x = 0; x < REGION_LENGTH; x++) {
                for (int y = 0; y < REGION_LENGTH; y++) {
                    int overlay = 0;
                    int shape = 0;
                    int settings = 0;
                    while (true) {
                        int attribute = unsignedShort(terrain, position);
                        position += 2;
                        if (attribute == 0) {
                            break;
                        }
                        if (attribute == 1) {
                            position++;
                            break;
                        }
                        if (attribute <= 49) {
                            overlay = unsignedShort(terrain, position) & 0x7fff;
                            position += 2;
                            shape = (attribute - 2) / 4;
                        } else if (attribute <= 81) {
                            settings = attribute - 49;
                        }
                    }
                    if (plane == 0 && WATER_OVERLAYS.contains(overlay) && shape == 0 && (settings & 1) == 0) {
                        water.set(x * REGION_LENGTH + y);
                    }
                    if (plane == 1 && (settings & 2) != 0) {
                        water.clear(x * REGION_LENGTH + y);
                    }
                }
            }
        }
        obstacles.removeFrom(regionId, water);
        return water;
    }

    private static Offset[][] turnMasks() {
        int count = DIRECTION_COUNT / 2;
        Offset[][] turns = new Offset[BoatSize.values().length * count][];
        for (BoatSize size : BoatSize.values()) {
            for (int heading = 0; heading < count; heading++) {
                turns[size.ordinal() * count + heading] = SailingMasks.turn(size, heading);
            }
        }
        return turns;
    }

    private static int unsignedShort(byte[] data, int offset) {
        return (data[offset] & 0xff) << 8 | data[offset + 1] & 0xff;
    }

    private WorldPoint point(int key) {
        return new WorldPoint(x(key), y(key), 0);
    }

    private int key(int x, int y) {
        return (x - minX) * height + y - minY;
    }

    private int x(int key) {
        return key / height + minX;
    }

    private int y(int key) {
        return key % height + minY;
    }

    private static int state(int tile, int heading) {
        return tile * HEADING_STATES + heading;
    }

    private static int tile(int state) {
        return state / HEADING_STATES;
    }

    private static int heading(int state) {
        return state % HEADING_STATES;
    }

    private boolean insideBounds(int x, int y) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY;
    }

    private static int minimumPortCoordinate(boolean horizontal) {
        int minimum = Integer.MAX_VALUE;
        for (Port port : Port.values()) {
            int coordinate = horizontal ? port.navigationLocation.getX() : port.navigationLocation.getY();
            minimum = Math.min(minimum, coordinate);
        }
        return minimum;
    }

    private static int maximumPortCoordinate(boolean horizontal) {
        int maximum = Integer.MIN_VALUE;
        for (Port port : Port.values()) {
            int coordinate = horizontal ? port.navigationLocation.getX() : port.navigationLocation.getY();
            maximum = Math.max(maximum, coordinate);
        }
        return maximum;
    }

    private static final class Visit {
        private final int state;
        private final double estimate;
        private final int ticks;
        private final int turns;
        private final Visit previous;

        private Visit(int state, double estimate, int ticks, int turns, Visit previous) {
            this.previous = previous;
            this.state = state;
            this.estimate = estimate;
            this.ticks = ticks;
            this.turns = turns;
        }
    }

    private final class PathSearch implements SailingSearch {
        private final WorldPoint from;
        private final WorldPoint to;
        private final int destination;
        private final int startState;
        private final int arrivalHeading;

        private final int terrainRadius;
        private final Map<Integer, Visit> best = new HashMap<>();
        private final PriorityQueue<Visit> queue =
                new PriorityQueue<>(Comparator.comparingDouble((Visit visit) -> visit.estimate)
                        .thenComparingInt(visit -> visit.turns)
                        .thenComparingInt(visit -> -visit.ticks));
        private Optional<RouteLeg> result;
        private int expandedStates;
        private boolean endpointsChecked;

        private PathSearch(
                WorldPoint from,
                WorldPoint to,
                BoatSize boatSize,
                int start,
                int destination,
                int departure,
                int arrival) {
            this.from = from;
            this.to = to;
            this.destination = destination;
            terrainRadius = (int) Math.ceil(Math.hypot(boatSize.length / 2.0, boatSize.width / 2.0) + 2);
            startState = state(start, departure);
            arrivalHeading = arrival;

            Visit first = new Visit(startState, destinationDistances[start], 0, 0, null);
            best.put(startState, first);
            queue.add(first);
        }

        @Override
        public boolean advance(int maximumExpandedStates) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException("Sailing search cancelled");
            }
            if (result != null) {
                return true;
            }
            if (!endpointsChecked) {
                if (!terrainLoaded(from.getX(), from.getY()) || !terrainLoaded(to.getX(), to.getY())) {
                    return false;
                }
                if (destinationDistances[tile(startState)] == Integer.MAX_VALUE
                        || (tile(startState) == destination && preparedMoves[destination] == 0)) {
                    result = Optional.empty();
                    return true;
                }
                endpointsChecked = true;
            }
            int initialExpandedStates = expandedStates;
            while (!queue.isEmpty() && expandedStates - initialExpandedStates < maximumExpandedStates) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new CancellationException("Sailing search cancelled");
                }
                Visit visit = queue.remove();
                if (visit != best.get(visit.state)) {
                    continue;
                }
                int tile = tile(visit.state);
                if (tile == destination
                        && (arrivalHeading == INITIAL_HEADING || heading(visit.state) == arrivalHeading)) {
                    List<WorldPoint> points = compressPath(path(visit));
                    double distance = 0;
                    for (int i = 1; i < points.size(); i++) {
                        distance += distance(points.get(i - 1), points.get(i));
                    }
                    result = Optional.of(new RouteLeg(null, null, distance, points, visit.ticks));
                    return true;
                }

                int x = x(tile);
                int y = y(tile);
                if (!terrainLoaded(x, y)) {
                    queue.add(visit);
                    return false;
                }
                expandedStates++;
                int previousHeading = heading(visit.state);
                for (int bits = preparedMoves[tile]; bits != 0; bits &= bits - 1) {
                    Move move = moves.moves.get(Integer.numberOfTrailingZeros(bits));
                    int next = tile + move.dx * height + move.dy;
                    int nextState = state(next, move.heading);
                    int ticks = visit.ticks + move.ticks;
                    int turns = visit.turns;
                    if (previousHeading != INITIAL_HEADING && previousHeading != move.heading) {
                        ticks += SailingMoves.turnTicks(previousHeading, move.heading);
                        turns++;
                    }
                    Visit known = best.get(nextState);
                    if (known != null && (ticks > known.ticks || ticks == known.ticks && turns >= known.turns)
                            || !turnFits(tile, previousHeading, move.heading)) {
                        continue;
                    }
                    Visit candidate = new Visit(
                            nextState, ticks + heuristicWeight * destinationDistances[next], ticks, turns, visit);
                    best.put(nextState, candidate);
                    queue.add(candidate);
                }
            }
            if (queue.isEmpty()) {
                result = Optional.empty();
            }
            return result != null;
        }

        private boolean terrainLoaded(int x, int y) {
            for (int regionX = Math.max(minX, x - terrainRadius) >> 6;
                    regionX <= Math.min(maxX, x + terrainRadius) >> 6;
                    regionX++) {
                for (int regionY = Math.max(minY, y - terrainRadius) >> 6;
                        regionY <= Math.min(maxY, y + terrainRadius) >> 6;
                        regionY++) {
                    if (region(regionX * 256 + regionY) == null) {
                        return false;
                    }
                }
            }
            return true;
        }

        @Override
        public Optional<RouteLeg> result() {
            if (result == null) {
                throw new IllegalStateException("Sailing search is not complete");
            }
            return result;
        }

        @Override
        public int expandedStates() {
            return expandedStates;
        }
    }

    private static final class CompletedSearch implements SailingSearch {
        private final Optional<RouteLeg> result;

        private CompletedSearch(Optional<RouteLeg> result) {
            this.result = result;
        }

        @Override
        public boolean advance(int maximumExpandedStates) {
            return true;
        }

        @Override
        public Optional<RouteLeg> result() {
            return result;
        }

        @Override
        public int expandedStates() {
            return 0;
        }
    }
}
