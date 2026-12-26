package com.harbourmaster.data;

import com.google.common.math.IntMath;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.TravelStep;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.runelite.api.coords.WorldPoint;

public final class PortGraph {
    public static final int ROUTE_FOLLOW_DISTANCE = 4;
    private static final int PORT_COUNT = Port.values().length;
    private SailingRouter router;
    private SailingMoves moves;
    private final boolean background;
    private final Map<Integer, Optional<RouteLeg>> routes = new HashMap<>();
    private final Map<Port, Optional<RouteLeg>> boatRoutes = new EnumMap<>(Port.class);
    private final Map<PositionRouteKey, Optional<RouteLeg>> preparedBoatRoutes = new HashMap<>();
    private final Map<BoatSize, Map<Integer, Optional<RouteLeg>>> precomputedRoutes = new EnumMap<>(BoatSize.class);
    private final Map<BoatSize, Map<List<Object>, Optional<RouteLeg>>> precomputedPortalSegments =
            new EnumMap<>(BoatSize.class);
    private final Map<List<Object>, Optional<RouteLeg>> portalSegments = new HashMap<>();
    private final Map<Integer, Optional<RouteLeg>> shortcutRoutes = new HashMap<>();
    private final Map<Port, RouteLeg> shortcutBoatRoutes = new EnumMap<>(Port.class);
    private boolean shortcuts;
    private SailingDangers dangers;
    private int damageReduction = -1;

    private BoatSize boatSize = BoatSize.SLOOP;
    private WorldPoint boatPosition;
    private boolean missingRoutes;

    public PortGraph(SailingRouter router) {
        this(router, BoatSize.SLOOP, new SailingMoves(SailingMoves.DEFAULT_SPEED), false);
    }

    private PortGraph(SailingRouter router, BoatSize boatSize, SailingMoves moves, boolean background) {
        this.router = router;
        this.boatSize = boatSize;
        this.moves = moves;
        this.background = background;
    }

    public boolean setSpeed(double speed) {
        if (moves.speed == speed) {
            return false;
        }
        moves = new SailingMoves(speed);
        router = router.withSpeed(speed);
        resetRoutes();
        return true;
    }

    public boolean setBoatSize(BoatSize boatSize) {
        if (this.boatSize == boatSize) {
            return false;
        }
        this.boatSize = boatSize;
        resetRoutes();
        return true;
    }

    public boolean setDangerAvoidance(SailingDangers dangers, int damageReduction) {
        if (this.damageReduction == damageReduction) {
            return false;
        }
        this.dangers = dangers;
        this.damageReduction = damageReduction;
        router = router.avoidingDanger(dangers, damageReduction);
        resetRoutes();
        return true;
    }

    private void resetRoutes() {
        routes.clear();
        restoreRoutes(precomputedRoutes.getOrDefault(boatSize, Map.of()), routes);
        boatRoutes.clear();
        preparedBoatRoutes.clear();
        portalSegments.clear();
        restoreRoutes(precomputedPortalSegments.getOrDefault(boatSize, Map.of()), portalSegments);
        shortcutRoutes.clear();
        shortcutBoatRoutes.clear();
        missingRoutes = false;
    }

    private <K> void restoreRoutes(Map<K, Optional<RouteLeg>> saved, Map<K, Optional<RouteLeg>> destination) {
        saved.forEach((key, route) -> {
            if (route.isEmpty() || damageReduction < 0 || dangers.allows(route.get(), boatSize, damageReduction)) {
                destination.put(
                        key,
                        moves.speed == SailingRouteCache.GENERATION_SPEED
                                ? route
                                : route.map(leg -> new RouteLeg(
                                        leg.from, leg.to, leg.distance, leg.points, moves.travelTicks(leg.points))));
            }
        });
    }

    public boolean hasMissingRoutes() {
        return missingRoutes;
    }

    public void clearMissingRoutes() {
        missingRoutes = false;
    }

    public void loadRoutes(
            BoatSize boatSize,
            Map<Integer, Optional<RouteLeg>> routes,
            Map<List<Object>, Optional<RouteLeg>> portalSegments) {
        precomputedRoutes.put(boatSize, routes);
        precomputedPortalSegments.put(boatSize, portalSegments);
        if (this.boatSize == boatSize) {
            restoreRoutes(routes, this.routes);
            restoreRoutes(portalSegments, this.portalSegments);
            shortcutRoutes.clear();
        }
    }

    public Optional<RouteLeg> routeFromPosition(WorldPoint position, Port destination) {
        RouteLeg previous = shortcutBoatRoutes.get(destination);
        Optional<RouteLeg> remaining =
                shortcuts && previous != null ? remainingShortcut(previous, position) : Optional.empty();
        // Skip direct searches only when even straight sailing cannot beat the cached journey.
        if (remaining.isEmpty()
                || openWaterTicks(position, destination.navigationLocation)
                        < remaining.get().travelTicks()) {
            Optional<RouteLeg> sailing = sailingFromPosition(position, destination);
            if (sailing.isPresent()
                    && (remaining.isEmpty()
                            || sailing.get().travelTicks() < remaining.get().travelTicks())) {
                remaining = sailing;
            }
        }
        Optional<RouteLeg> route = withShortcuts(null, position, destination, remaining);
        shortcutBoatRoutes.remove(destination);
        route.filter(leg -> !leg.sailingOnly()).ifPresent(leg -> shortcutBoatRoutes.put(destination, leg));
        return route;
    }

    private Optional<RouteLeg> remainingShortcut(RouteLeg route, WorldPoint position) {
        RouteLeg best = null;
        for (int index = 0; index < route.steps.size(); index++) {
            TravelStep step = route.steps.get(index);
            if (step.kind != TravelStep.Kind.SAIL) {
                continue;
            }
            Optional<RouteLeg> remaining = nearbyRemainingRoute(step.points, null, position);
            if (remaining.isEmpty()) {
                continue;
            }
            List<TravelStep> steps = new ArrayList<>();
            steps.add(new TravelStep(
                    TravelStep.Kind.SAIL, step.instruction, remaining.get().travelTicks() + 1, remaining.get().points));
            steps.addAll(route.steps.subList(index + 1, route.steps.size()));
            double distance = remaining.get().distance;
            for (TravelStep next : route.steps.subList(index + 1, route.steps.size())) {
                if (next.kind == TravelStep.Kind.SAIL) {
                    for (int point = 1; point < next.points.size(); point++) {
                        distance += distance(next.points.get(point - 1), next.points.get(point));
                    }
                }
            }
            RouteLeg candidate = new RouteLeg(null, route.to, distance, List.of(), steps);
            if (best == null || candidate.travelTicks() < best.travelTicks()) {
                best = candidate;
            }
        }
        return Optional.ofNullable(best);
    }

    private Optional<RouteLeg> sailingFromPosition(WorldPoint position, Port destination) {
        if (!position.equals(boatPosition)) {
            WorldPoint previousPosition = boatPosition;
            boatPosition = position;
            for (Port port : Port.values()) {
                Optional<RouteLeg> current = boatRoutes.get(port);
                if (current == null || !current.isPresent()) {
                    boatRoutes.remove(port);
                    continue;
                }
                Optional<RouteLeg> remaining = nearbyRemainingRoute(current.get(), position);
                if (remaining.isPresent()) {
                    boatRoutes.put(port, remaining);
                    preparedBoatRoutes.put(new PositionRouteKey(position, port), remaining);
                    continue;
                }
                boatRoutes.remove(port);
            }
            preparedBoatRoutes
                    .keySet()
                    .removeIf(key -> !key.position.equals(position)
                            && (previousPosition == null || !key.position.equals(previousPosition)));
        }
        PositionRouteKey key = new PositionRouteKey(position, destination);
        Optional<RouteLeg> prepared = preparedBoatRoutes.get(key);
        if (prepared != null) {
            return boatRoutes.computeIfAbsent(destination, ignored -> prepared);
        }
        Optional<RouteLeg> cached = boatRoutes.get(destination);
        if (cached != null) {
            return cached;
        }
        Optional<RouteLeg> reusable = reusableBoatRoute(position, destination);
        if (reusable.isPresent()) {
            preparedBoatRoutes.put(key, reusable);
            boatRoutes.put(destination, reusable);
            return reusable;
        }
        if (background) {
            return boatRoutes.computeIfAbsent(destination, port -> searchRoute(null, position, port));
        }
        missingRoutes = true;
        return Optional.empty();
    }

    public Optional<RouteLeg> route(Port from, Port to) {
        Optional<RouteLeg> sailing = sailingRoute(from, to);
        if (!shortcuts || from == null || to == null || from == to) {
            return sailing;
        }
        int key = routeKey(from, to);
        Optional<RouteLeg> cached = shortcutRoutes.get(key);
        if (cached != null) {
            return cached;
        }
        Optional<RouteLeg> route = withShortcuts(from, from.navigationLocation, to, sailing);
        if (!missingRoutes) {
            shortcutRoutes.put(key, route);
        }
        return route;
    }

    private Optional<RouteLeg> sailingRoute(Port from, Port to) {
        if (from == null || to == null) {
            return Optional.empty();
        }
        if (from == to) {
            return Optional.of(new RouteLeg(from, to, 0, List.of(from.navigationLocation), 0));
        }
        int key = routeKey(from, to);
        if (routes.containsKey(key)) {
            return routes.get(key);
        }
        if (background) {
            return searchRoute(from, from.navigationLocation, to);
        }
        missingRoutes = true;
        return Optional.empty();
    }

    public PortGraph detachedSnapshot(WorldPoint position) {
        PortGraph snapshot = new PortGraph(router, boatSize, moves, true);
        snapshot.dangers = dangers;
        snapshot.damageReduction = damageReduction;
        snapshot.routes.putAll(routes);
        snapshot.shortcuts = shortcuts;
        snapshot.portalSegments.putAll(portalSegments);
        snapshot.shortcutRoutes.putAll(shortcutRoutes);
        snapshot.shortcutBoatRoutes.putAll(shortcutBoatRoutes);
        snapshot.preparedBoatRoutes.putAll(preparedBoatRoutes);
        if (position != null) {
            for (Port port : Port.values()) {
                Optional<RouteLeg> route = preparedBoatRoutes.get(new PositionRouteKey(position, port));
                if (route == null && position.equals(boatPosition)) {
                    route = boatRoutes.get(port);
                }
                if (route != null) {
                    snapshot.boatRoutes.put(port, route);
                }
            }
        }
        snapshot.boatPosition = position;
        return snapshot;
    }

    public void mergeComputedRoutes(PortGraph computed) {
        routes.putAll(computed.routes);
        portalSegments.keySet().removeIf(key -> (Boolean) key.get(4));
        portalSegments.putAll(computed.portalSegments);
        shortcutRoutes.putAll(computed.shortcutRoutes);
        shortcutBoatRoutes.putAll(computed.shortcutBoatRoutes);
        if (computed.boatPosition != null) {
            for (Map.Entry<Port, Optional<RouteLeg>> entry : computed.boatRoutes.entrySet()) {
                preparedBoatRoutes.put(new PositionRouteKey(computed.boatPosition, entry.getKey()), entry.getValue());
            }
        }
        missingRoutes = false;
    }

    public boolean setShortcuts(boolean enabled) {
        if (shortcuts == enabled) {
            return false;
        }
        shortcuts = enabled;
        shortcutBoatRoutes.clear();
        return true;
    }

    private Optional<RouteLeg> withShortcuts(Port from, WorldPoint position, Port to, Optional<RouteLeg> direct) {
        if (!shortcuts || to == null) {
            return direct;
        }
        RouteLeg best = direct.orElse(null);
        for (SailingShortcut shortcut : SailingShortcut.GWENITH) {
            WorldPoint entry = shortcut.approach(boatSize);
            WorldPoint exit = shortcut.departure(boatSize);
            double portalTicks = 2 + openWaterTicks(entry, shortcut.entrance) + openWaterTicks(shortcut.exit, exit);
            double minimum =
                    openWaterTicks(position, entry) + openWaterTicks(exit, to.navigationLocation) + portalTicks + 2;
            if (best != null && minimum >= best.travelTicks()) {
                continue;
            }
            Optional<RouteLeg> approach = portalSegment(position, entry, -1, shortcut.entryHeading, from == null);
            Optional<RouteLeg> departure = portalSegment(exit, to.navigationLocation, shortcut.exitHeading, -1, false);
            if (approach.isEmpty() || departure.isEmpty()) {
                continue;
            }
            double distance = approach.get().distance + departure.get().distance;
            RouteLeg candidate = new RouteLeg(
                    from,
                    to,
                    distance,
                    List.of(),
                    List.of(
                            new TravelStep(
                                    TravelStep.Kind.SAIL,
                                    "Sail to the " + shortcut.name.toLowerCase(java.util.Locale.ROOT),
                                    approach.get().travelTicks() + 1,
                                    approach.get().points),
                            new TravelStep(
                                    TravelStep.Kind.PORTAL,
                                    "Enter the " + shortcut.name.toLowerCase(java.util.Locale.ROOT),
                                    portalTicks,
                                    List.of(entry, exit)),
                            new TravelStep(
                                    TravelStep.Kind.SAIL,
                                    "Sail to " + to.name,
                                    departure.get().travelTicks() + 1,
                                    departure.get().points)));
            if (best == null || candidate.travelTicks() < best.travelTicks()) {
                best = candidate;
            }
        }
        return Optional.ofNullable(best);
    }

    private Optional<RouteLeg> portalSegment(
            WorldPoint from, WorldPoint to, int departure, int arrival, boolean moving) {
        List<Object> key = List.of(from, to, departure, arrival, moving);
        if (portalSegments.containsKey(key)) {
            return portalSegments.get(key);
        }
        if (moving) {
            Optional<RouteLeg> remaining = portalSegments.entrySet().stream()
                    .filter(entry -> entry.getKey().get(1).equals(to)
                            && entry.getKey().get(3).equals(arrival))
                    .map(Map.Entry::getValue)
                    .filter(Optional::isPresent)
                    .map(route -> nearbyRemainingRoute(route.get(), from))
                    .filter(Optional::isPresent)
                    .map(Optional::get)
                    .min(Comparator.comparingDouble(RouteLeg::travelTicks));
            // Keep only the latest moving approach to each portal.
            portalSegments
                    .keySet()
                    .removeIf(cached -> (Boolean) cached.get(4) && cached.get(1).equals(to));
            if (remaining.isPresent()) {
                portalSegments.put(key, remaining);
                return remaining;
            }
        }
        if (background) {
            return portalSegments.computeIfAbsent(key, ignored -> router.route(from, to, boatSize, departure, arrival));
        }
        missingRoutes = true;
        return Optional.empty();
    }

    private Optional<RouteLeg> reusableBoatRoute(WorldPoint position, Port destination) {
        Optional<RouteLeg> prepared = preparedBoatRoutes.values().stream()
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(route -> route.to == destination)
                .map(route -> nearbyRemainingRoute(route, position))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .min(Comparator.comparingDouble(RouteLeg::travelTicks));
        if (prepared.isPresent()) {
            return prepared;
        }
        WorldPoint portalDeparture = SailingShortcut.GWENITH.stream()
                .filter(shortcut -> onSegment(position, shortcut.exit, shortcut.departure(boatSize)))
                .map(shortcut -> shortcut.departure(boatSize))
                .findFirst()
                .orElse(null);
        Optional<RouteLeg> departure = portalSegments.entrySet().stream()
                .filter(entry -> entry.getKey().get(1).equals(destination.navigationLocation))
                .flatMap(entry -> entry.getValue().stream())
                .map(route -> route.points.get(0).equals(portalDeparture)
                        ? Optional.of(route)
                        : nearbyRemainingRoute(route, position))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .min(Comparator.comparingDouble(RouteLeg::travelTicks));
        if (departure.isPresent()) {
            return departure.map(leg -> new RouteLeg(null, destination, leg.distance, leg.points, leg.travelTicks()));
        }
        return routes.values().stream()
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(route -> route.to == destination)
                .map(route -> nearbyRemainingRoute(route, position))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .min(Comparator.comparing(
                                (RouteLeg route) -> !route.points.get(0).equals(position))
                        .thenComparingDouble(RouteLeg::travelTicks));
    }

    private double openWaterTicks(WorldPoint from, WorldPoint to) {
        return moves.openWaterTicks(to.getX() - from.getX(), to.getY() - from.getY());
    }

    private Optional<RouteLeg> searchRoute(Port from, WorldPoint position, Port to) {
        Optional<RouteLeg> sailing = router.route(position, to.navigationLocation, boatSize);
        Optional<RouteLeg> outward =
                sailing.map(leg -> new RouteLeg(from, to, leg.distance, leg.points, leg.travelTicks()));
        if (from != null) {
            routes.put(routeKey(from, to), outward);
            routes.put(routeKey(to, from), sailing.map(leg -> {
                List<WorldPoint> points = new ArrayList<>(leg.points);
                Collections.reverse(points);
                return new RouteLeg(to, from, leg.distance, points, leg.travelTicks());
            }));
        }
        return outward;
    }

    private Optional<RouteLeg> nearbyRemainingRoute(RouteLeg route, WorldPoint position) {
        return nearbyRemainingRoute(route.points, route.to, position);
    }

    private Optional<RouteLeg> nearbyRemainingRoute(List<WorldPoint> points, Port destination, WorldPoint position) {
        if (points.size() == 1 && points.get(0).equals(position)) {
            return Optional.of(new RouteLeg(null, destination, 0, points, 0));
        }
        int closest = -1;
        double closestDistance = ROUTE_FOLLOW_DISTANCE;
        WorldPoint start = null;
        double passed = 0;
        for (int index = 1; index < points.size(); index++) {
            WorldPoint from = points.get(index - 1);
            WorldPoint to = points.get(index);
            if (from.getPlane() != position.getPlane() || to.getPlane() != position.getPlane() || from.equals(to)) {
                continue;
            }
            int dx = to.getX() - from.getX();
            int dy = to.getY() - from.getY();
            int x = position.getX() - from.getX();
            int y = position.getY() - from.getY();
            int squared = dx * dx + dy * dy;
            int progress = Math.max(0, Math.min(squared, x * dx + y * dy));
            double fraction = (double) progress / squared;
            double deviation = Math.hypot(x - dx * fraction, y - dy * fraction);
            if (deviation > closestDistance) {
                continue;
            }
            // An intermediate heading may span many tiles between whole coordinates. Draw from
            // the last whole point on the checked line, but time from the actual projection.
            int steps = IntMath.gcd(Math.abs(dx), Math.abs(dy));
            int step = progress / (squared / steps);
            start = new WorldPoint(
                    from.getX() + dx * step / steps, from.getY() + dy * step / steps, position.getPlane());
            passed = (double) (progress % (squared / steps)) / squared;
            closest = index;
            closestDistance = deviation;
            if (deviation == 0) {
                break;
            }
        }
        if (closest == -1) {
            return Optional.empty();
        }
        WorldPoint from = points.get(closest - 1);
        WorldPoint to = points.get(closest);
        List<WorldPoint> remaining = new ArrayList<>();
        if (!start.equals(to)) {
            remaining.add(start);
        }
        remaining.addAll(points.subList(closest, points.size()));
        double distance = -passed * distance(from, to);
        for (int index = 1; index < remaining.size(); index++) {
            distance += distance(remaining.get(index - 1), remaining.get(index));
        }
        double ticks = moves.travelTicks(remaining) - passed * openWaterTicks(from, to);
        return Optional.of(new RouteLeg(null, destination, distance, remaining, ticks));
    }

    private static boolean onSegment(WorldPoint point, WorldPoint from, WorldPoint to) {
        if (point.getPlane() != from.getPlane() || point.getPlane() != to.getPlane()) {
            return false;
        }
        int horizontal = to.getX() - from.getX();
        int vertical = to.getY() - from.getY();
        int pointHorizontal = point.getX() - from.getX();
        int pointVertical = point.getY() - from.getY();
        return pointHorizontal * vertical == pointVertical * horizontal
                && pointHorizontal * horizontal + pointVertical * vertical >= 0
                && pointHorizontal * horizontal + pointVertical * vertical
                        <= horizontal * horizontal + vertical * vertical;
    }

    private static double distance(WorldPoint from, WorldPoint to) {
        return Math.hypot(to.getX() - from.getX(), to.getY() - from.getY());
    }

    static int routeKey(Port from, Port to) {
        return from.ordinal() * PORT_COUNT + to.ordinal();
    }

    private static final class PositionRouteKey {
        private final WorldPoint position;
        private final Port port;

        private PositionRouteKey(WorldPoint position, Port port) {
            this.position = position;
            this.port = port;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof PositionRouteKey)) {
                return false;
            }
            PositionRouteKey key = (PositionRouteKey) other;
            return position.equals(key.position) && port == key.port;
        }

        @Override
        public int hashCode() {
            return 31 * position.hashCode() + port.hashCode();
        }
    }
}
