package com.harbourmaster.optimizer;

import com.harbourmaster.data.PortGraph;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteEvent;
import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.RoutePlan;
import com.harbourmaster.model.RouteStop;
import com.harbourmaster.model.TravelContext;
import com.harbourmaster.model.TravelMethod;
import com.harbourmaster.model.TravelStep;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import net.runelite.api.coords.WorldPoint;

final class TravelRoutePlanner {
    private static final int PORT_COUNT = Port.values().length;
    private static final int CARGO_FLAG = 1;
    private static final int ACCEPT_FLAG = 2;
    private static final int JOURNEY_VARIANTS = 4;

    private final PortGraph graph;
    private final TravelContext travel;
    private final Map<List<Port>, Optional<RouteLeg>> playerRoutes = new HashMap<>();
    private final Journey[][][] cachedJourneys = new Journey[PORT_COUNT * PORT_COUNT][][];
    private final Map<List<Object>, Journey[]> initialJourneys = new HashMap<>();

    TravelRoutePlanner(PortGraph graph, TravelContext travel) {
        this.graph = graph;
        this.travel = travel;
    }

    RoutePlan plan(
            Port start,
            WorldPoint boatPosition,
            List<RouteEvent> events,
            RouteStates progress,
            Port firstStop,
            double budget) {
        if (travel.boat == 0 || boatPosition == null && (start == null || travel.boatPort == null)) {
            return RoutePlan.unavailable("Board your courier boat to establish its location");
        }
        if (events.isEmpty()) {
            return RoutePlan.empty();
        }
        int stateCount = progress.next.length;
        Visit[] states = new Visit[stateCount];
        states[0] = new Visit(start, travel.boatPort, 0, null, null, null);
        for (int state = 0; state < stateCount - 1; state++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException("Courier plan cancelled");
            }
            Visit visits = states[state];
            if (visits == null) {
                continue;
            }
            for (int moves = progress.next[state]; moves != 0; moves &= moves - 1) {
                int index = Integer.numberOfTrailingZeros(moves);
                RouteEvent event = events.get(index);
                if (state == 0 && firstStop != null && event.port != firstStop) {
                    continue;
                }
                int next = state + progress.increments[index];
                for (Visit visit = visits; visit != null; visit = visit.next) {
                    for (Journey journey : journeys(visit, event, progress.loaded[state], state == 0, boatPosition)) {
                        double ticks = visit.ticks + journey.leg.travelTicks();
                        if (ticks <= budget) {
                            add(states, next, visit, event, journey, ticks);
                        }
                    }
                }
            }
        }
        Visit best = null;
        for (Visit visit = states[stateCount - 1]; visit != null; visit = visit.next) {
            if (best == null || visit.ticks < best.ticks) {
                best = visit;
            }
        }
        if (best == null) {
            return RoutePlan.unavailable("No complete route with your enabled travel methods");
        }
        List<Visit> ordered = new ArrayList<>();
        for (Visit visit = best; visit.previous != null; visit = visit.previous) {
            // Build backwards so local offers precede pickups and their boat moves, but never a delivery.
            int index = ordered.size();
            if (visit.event.action == RouteEvent.Action.PICKUP && visit.previous.player == visit.player) {
                while (index > 0) {
                    Visit next = ordered.get(index - 1);
                    if (next.event.action != RouteEvent.Action.ACCEPT || !next.leg.steps.isEmpty()) {
                        break;
                    }
                    index--;
                }
            }
            ordered.add(index, visit);
        }
        Collections.reverse(ordered);
        List<RouteLeg> legs = new ArrayList<>();
        List<RouteStop> stops = new ArrayList<>();
        for (Visit visit : ordered) {
            if (!visit.leg.steps.isEmpty()) {
                legs.add(visit.leg);
            }
            if (stops.isEmpty() || stops.get(stops.size() - 1).port != visit.player || !visit.leg.steps.isEmpty()) {
                stops.add(new RouteStop(visit.player, List.of(visit.event), visit.leg));
                continue;
            }
            RouteStop previous = stops.remove(stops.size() - 1);
            List<RouteEvent> grouped = new ArrayList<>(previous.events);
            int positionInStop = grouped.size();
            if (visit.event.action == RouteEvent.Action.ACCEPT) {
                while (positionInStop > 0 && grouped.get(positionInStop - 1).action == RouteEvent.Action.PICKUP) {
                    positionInStop--;
                }
            }
            grouped.add(positionInStop, visit.event);
            stops.add(new RouteStop(visit.player, grouped, previous.arrival));
        }
        return new RoutePlan(
                true, "", legs.stream().mapToDouble(leg -> leg.distance).sum(), legs, stops);
    }

    private Journey[] journeys(
            Visit visit, RouteEvent event, boolean loaded, boolean initial, WorldPoint boatPosition) {
        // A board check can differ from an acceptance on the same board, so it is kept out of the caches.
        if (event.action == RouteEvent.Action.CHECK) {
            return findJourneys(visit, event, loaded, initial, boatPosition).toArray(new Journey[0]);
        }
        boolean accept = event.visitsBoard();
        if (visit.player == null || visit.boat == null) {
            return initialJourneys.computeIfAbsent(
                    Arrays.asList(visit.player, visit.boat, event.port, accept, loaded, initial, boatPosition),
                    ignored -> findJourneys(visit, event, loaded, initial, boatPosition)
                            .toArray(new Journey[0]));
        }
        // Once docked, only the two ports, destination and cargo rules affect the choices.
        int origin = visit.player.ordinal() * PORT_COUNT + visit.boat.ordinal();
        Journey[][] routes = cachedJourneys[origin];
        if (routes == null) {
            cachedJourneys[origin] = routes = new Journey[JOURNEY_VARIANTS * PORT_COUNT][];
        }
        int destination =
                event.port.ordinal() * JOURNEY_VARIANTS + (accept ? ACCEPT_FLAG : 0) + (loaded ? CARGO_FLAG : 0);
        if (routes[destination] == null) {
            routes[destination] =
                    findJourneys(visit, event, loaded, initial, boatPosition).toArray(new Journey[0]);
        }
        return routes[destination];
    }

    private List<Journey> findJourneys(
            Visit visit, RouteEvent event, boolean loaded, boolean initial, WorldPoint boatPosition) {
        List<Journey> result = new ArrayList<>();
        boolean canLeave = !travel.carryingCargo && visit.boat != null;
        if (event.visitsBoard()) {
            if (visit.player == event.port && visit.boat != null) {
                // A later pickup or departure can bring the boat here after accepting.
                return List.of(new Journey(visit.boat, empty(visit.player)));
            }
            if (canLeave
                    // Only leave the boat behind for a board check if it can be brought there later.
                    && (event.action == RouteEvent.Action.ACCEPT || travel.canMoveBoatTo(event.port))) {
                playerRoute(visit.player, event.port, visit.boat)
                        .ifPresent(leg -> result.add(new Journey(visit.boat, leg)));
            }
        }
        // A cargo action always takes place with the courier boat at this port.
        if (visit.boat == event.port && visit.player == event.port) {
            result.add(new Journey(visit.boat, empty(visit.player)));
            return result;
        }
        RouteLeg back = null;
        if (visit.player == visit.boat || visit.boat == null && initial && travel.aboard) {
            back = empty(visit.player);
        } else if (canLeave) {
            back = playerRoute(visit.player, visit.boat, visit.boat).orElse(null);
        }
        // All journeys bringing the boat to the event leave the same choices for the next action.
        RouteLeg best = null;
        if (back != null) {
            RouteLeg sailing = (visit.boat == null
                            ? graph.routeFromPosition(boatPosition, event.port)
                            : graph.route(visit.boat, event.port))
                    .orElse(null);
            if (sailing != null) {
                best = join(visit.player, event.port, back, sailing);
            }
        }
        if (!loaded && canLeave && visit.player != null && travel.boatMove != null) {
            for (Port meeting : meetingPorts(visit, event.port)) {
                if (!travel.canMoveBoatTo(meeting)) {
                    continue;
                }
                RouteLeg outward =
                        playerRoute(visit.player, meeting, visit.boat).orElse(null);
                if (outward == null) {
                    continue;
                }
                boolean needsSailing = meeting != event.port;
                RouteLeg onward =
                        needsSailing ? graph.route(meeting, event.port).orElse(null) : null;
                if (needsSailing && onward == null) {
                    continue;
                }
                RouteLeg moved = join(visit.player, meeting, outward, travel.boatMove.leg(meeting, meeting));
                RouteLeg leg = needsSailing ? join(visit.player, event.port, moved, onward) : moved;
                if (best == null || leg.travelTicks() < best.travelTicks()) {
                    best = leg;
                }
            }
        }
        if (best != null) {
            result.add(new Journey(event.port, best));
        }
        return result;
    }

    private Set<Port> meetingPorts(Visit visit, Port destination) {
        Set<Port> ports = new LinkedHashSet<>(List.of(destination, visit.player));
        for (TravelMethod method : travel.methods) {
            if (method.destination != null) {
                ports.add(method.destination);
            }
        }
        ports.remove(visit.boat);
        return ports;
    }

    private Optional<RouteLeg> playerRoute(Port from, Port to, Port boat) {
        return playerRoutes.computeIfAbsent(List.of(from, to, boat), ignored -> findPlayerRoute(from, to, boat));
    }

    private Optional<RouteLeg> findPlayerRoute(Port from, Port to, Port boat) {
        if (from == to) {
            return Optional.of(empty(from));
        }
        List<RouteLeg> result = new ArrayList<>();
        for (TravelMethod method : travel.methods) {
            Port destination = method.boat == travel.boat && method.boat != 0 ? boat : method.destination;
            if (destination == null || method.origin != null && method.origin != from) {
                continue;
            }
            if (destination == to) {
                result.add(method.leg(from, destination));
                continue;
            }
            if (method.kind != TravelStep.Kind.TELEPORT) {
                continue;
            }
            // The wiki routes also use an amulet teleport to reach a charter crew.
            for (TravelMethod charter : travel.methods) {
                if (charter.kind != TravelStep.Kind.CHARTER
                        || charter.origin != destination
                        || charter.destination != to) {
                    continue;
                }
                result.add(join(from, to, method.leg(from, destination), charter.leg(destination, to)));
            }
        }
        return result.stream().min(Comparator.comparingDouble(RouteLeg::travelTicks));
    }

    private static void add(
            Visit[] states, int state, Visit previous, RouteEvent event, Journey journey, double ticks) {
        Visit tail = null;
        for (Visit visit = states[state]; visit != null; visit = visit.next) {
            if (visit.player == event.port && visit.boat == journey.boat) {
                if (visit.ticks <= ticks) {
                    return;
                }
                // Append improvements at the end to preserve the tie order of later visits.
                if (tail == null) {
                    states[state] = visit.next;
                } else {
                    tail.next = visit.next;
                }
            } else {
                tail = visit;
            }
        }
        Visit candidate = new Visit(event.port, journey.boat, ticks, previous, event, journey.leg);
        if (tail == null) {
            states[state] = candidate;
        } else {
            tail.next = candidate;
        }
    }

    private static RouteLeg empty(Port port) {
        return new RouteLeg(port, port, 0, List.of(), List.of());
    }

    private static RouteLeg join(Port from, Port to, RouteLeg first, RouteLeg second) {
        if (first.steps.isEmpty() && second.from == from && second.to == to) {
            return second;
        }
        List<TravelStep> steps = new ArrayList<>(first.steps);
        if (second.from != second.to || second.distance > 0 || !second.sailingOnly()) {
            steps.addAll(second.steps);
        }
        return new RouteLeg(from, to, first.distance + second.distance, List.of(), steps);
    }

    private static final class Journey {
        final Port boat;
        final RouteLeg leg;

        Journey(Port boat, RouteLeg leg) {
            this.boat = boat;
            this.leg = leg;
        }
    }

    private static final class Visit {
        final Port player;
        final Port boat;
        final double ticks;
        final Visit previous;
        Visit next;
        final RouteEvent event;
        final RouteLeg leg;

        Visit(Port player, Port boat, double ticks, Visit previous, RouteEvent event, RouteLeg leg) {
            this.player = player;
            this.boat = boat;
            this.ticks = ticks;
            this.previous = previous;
            this.event = event;
            this.leg = leg;
        }
    }
}
