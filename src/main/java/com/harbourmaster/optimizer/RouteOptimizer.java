package com.harbourmaster.optimizer;

import com.harbourmaster.data.PortGraph;
import com.harbourmaster.model.ActiveTask;
import com.harbourmaster.model.CourierTask;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteEvent;
import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.RoutePlan;
import com.harbourmaster.model.RouteStop;
import com.harbourmaster.model.TravelContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import net.runelite.api.coords.WorldPoint;

public final class RouteOptimizer {
    private static final double EPSILON = 0.0000001;
    private final PortGraph graph;
    private final TravelRoutePlanner travelPlanner;
    private RouteStates states;
    private double[] times = new double[0];
    private int[] parents = new int[0];

    public RouteOptimizer(PortGraph graph) {
        this(graph, null);
    }

    public RouteOptimizer(PortGraph graph, TravelContext travel) {
        this.graph = graph;
        travelPlanner = travel == null ? null : new TravelRoutePlanner(graph, travel);
    }

    public RoutePlan optimize(Port start, List<ActiveTask> tasks) {
        return optimize(start, null, tasks, null);
    }

    public RoutePlan optimize(Port start, WorldPoint boatPosition, List<ActiveTask> tasks, Port firstStop) {
        return plan(start, boatPosition, tasks, List.of(), 0, 0, firstStop, Double.POSITIVE_INFINITY);
    }

    public RoutePlan optimizeWithOffers(
            Port start,
            WorldPoint boatPosition,
            List<ActiveTask> held,
            List<CourierTask> offers,
            int freeSlots,
            int tasksUntilReset) {
        return optimizeWithOffers(
                start, boatPosition, held, offers, freeSlots, tasksUntilReset, Double.POSITIVE_INFINITY);
    }

    RoutePlan optimizeWithOffers(
            Port start,
            WorldPoint boatPosition,
            List<ActiveTask> held,
            List<CourierTask> offers,
            int freeSlots,
            int tasksUntilReset,
            double budget) {
        return plan(start, boatPosition, held, offers, freeSlots, tasksUntilReset, null, budget);
    }

    RoutePlan visitBoard(Port start, WorldPoint boatPosition, Port board) {
        CourierTask none = new CourierTask(-1, -1, "", 0, board, -1, "", 0, 0, board, board);
        List<RouteEvent> events = List.of(new RouteEvent(-1, none, RouteEvent.Action.CHECK, board, 0));
        RouteStates visit = new RouteStates(List.of(1), 0, 0, 0);
        return travelPlanner != null
                ? travelPlanner.plan(start, boatPosition, events, visit, null, Double.POSITIVE_INFINITY)
                : optimize(start, boatPosition, events, visit, null, Double.POSITIVE_INFINITY);
    }

    private RoutePlan plan(
            Port start,
            WorldPoint boatPosition,
            List<ActiveTask> held,
            List<CourierTask> offers,
            int freeSlots,
            int tasksUntilReset,
            Port firstStop,
            double budget) {
        List<RouteEvent> events = new ArrayList<>();
        List<Integer> taskLengths = new ArrayList<>();
        int initialCargo = 0;
        for (ActiveTask active : held) {
            if (active.definition == null) {
                return RoutePlan.unavailable("Unrecognized active task " + active.taskId);
            }
            if (active.isFinished()) {
                continue;
            }
            if (active.carried() > 0) {
                initialCargo |= 1 << events.size();
            }
            CourierTask task = active.definition;
            if (active.pickupRemaining() > 0) {
                events.add(new RouteEvent(
                        active.slot, task, RouteEvent.Action.PICKUP, task.pickup, active.pickupRemaining()));
            }
            events.add(new RouteEvent(
                    active.slot, task, RouteEvent.Action.DELIVER, task.delivery, active.deliveryRemaining()));
            taskLengths.add(active.pickupRemaining() > 0 ? 2 : 1);
        }
        for (CourierTask task : offers) {
            events.add(new RouteEvent(-1, task, RouteEvent.Action.ACCEPT, task.board, 0));
            events.add(new RouteEvent(-1, task, RouteEvent.Action.PICKUP, task.pickup, task.quantity));
            events.add(new RouteEvent(-1, task, RouteEvent.Action.DELIVER, task.delivery, task.quantity));
            taskLengths.add(3);
        }
        if (states == null || !states.matches(taskLengths, freeSlots, tasksUntilReset, initialCargo)) {
            states = new RouteStates(taskLengths, freeSlots, tasksUntilReset, initialCargo);
        }
        if (travelPlanner != null) {
            return travelPlanner.plan(start, boatPosition, events, states, firstStop, budget);
        }
        return optimize(start, boatPosition, events, states, firstStop, budget);
    }

    private RoutePlan optimize(
            Port start,
            WorldPoint boatPosition,
            List<RouteEvent> events,
            RouteStates states,
            Port firstStop,
            double budget) {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Courier plan cancelled");
        }
        if (events.isEmpty()) {
            return RoutePlan.empty();
        }
        if (start == null && boatPosition == null) {
            return RoutePlan.unavailable("Visit a known port to establish the route start");
        }
        int count = events.size();
        int positions = count + 1;
        double[][] journeys = new double[count][positions];
        for (int destination = 0; destination < count; destination++) {
            Port port = events.get(destination).port;
            RouteLeg approach = journey(start, boatPosition, port);
            journeys[destination][count] = approach == null ? Double.POSITIVE_INFINITY : approach.travelTicks();
            for (int origin = 0; origin < count; origin++) {
                RouteLeg leg = graph.route(events.get(origin).port, port).orElse(null);
                journeys[destination][origin] = leg == null ? Double.POSITIVE_INFINITY : leg.travelTicks();
            }
        }
        int complete = states.next.length - 1;
        // Every reachable cell is overwritten before it is read, except the starting sentinel.
        int cells = states.next.length * positions;
        if (times.length < cells) {
            times = new double[cells];
            parents = new int[cells];
        }
        times[count] = 0;
        for (int state = 0; state < complete; state++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException("Courier plan cancelled");
            }
            for (int moves = states.next[state]; moves != 0; moves &= moves - 1) {
                int next = Integer.numberOfTrailingZeros(moves);
                int combined = (state + states.increments[next]) * positions + next;
                double best = Double.POSITIVE_INFINITY;
                int parent = -1;
                if (state != 0 || firstStop == null || events.get(next).port == firstStop) {
                    for (int mask = states.previous[state]; mask != 0; mask &= mask - 1) {
                        int previous = Integer.numberOfTrailingZeros(mask);
                        double time = times[state * positions + previous] + journeys[next][previous];
                        if (time < best - EPSILON) {
                            best = time;
                            parent = previous;
                        }
                    }
                }
                // Only this state can reach the combined state by performing this event.
                times[combined] = best <= budget ? best : Double.POSITIVE_INFINITY;
                parents[combined] = parent;
            }
        }
        int last = -1;
        for (int mask = states.previous[complete]; mask != 0; mask &= mask - 1) {
            int event = Integer.numberOfTrailingZeros(mask);
            double time = times[complete * positions + event];
            if (Double.isFinite(time) && (last < 0 || time < times[complete * positions + last] - EPSILON)) {
                last = event;
            }
        }
        if (last < 0) {
            return RoutePlan.unavailable("Route unavailable: unknown or disconnected port");
        }

        List<RouteEvent> ordered = new ArrayList<>();
        for (int state = complete; state > 0; ) {
            ordered.add(events.get(last));
            int parent = parents[state * positions + last];
            state -= states.increments[last];
            last = parent;
        }
        Collections.reverse(ordered);
        List<RouteLeg> legs = new ArrayList<>();
        List<RouteStop> stops = new ArrayList<>();
        Port position = start;
        if (boatPosition != null) {
            legs.add(journey(start, boatPosition, ordered.get(0).port));
            position = ordered.get(0).port;
        }
        for (RouteEvent event : ordered) {
            if (position != event.port) {
                legs.add(graph.route(position, event.port).orElseThrow(IllegalStateException::new));
                position = event.port;
            }
            if (stops.isEmpty() || stops.get(stops.size() - 1).port != event.port) {
                stops.add(new RouteStop(event.port, List.of(event)));
            } else {
                List<RouteEvent> grouped = new ArrayList<>(stops.remove(stops.size() - 1).events);
                int positionInStop = grouped.size();
                if (event.action == RouteEvent.Action.ACCEPT) {
                    while (positionInStop > 0 && grouped.get(positionInStop - 1).action == RouteEvent.Action.PICKUP) {
                        positionInStop--;
                    }
                }
                grouped.add(positionInStop, event);
                stops.add(new RouteStop(event.port, grouped));
            }
        }
        return new RoutePlan(
                true, "", legs.stream().mapToDouble(leg -> leg.distance).sum(), legs, stops);
    }

    public RoutePlan relocate(RoutePlan plan, Port start, WorldPoint boatPosition) {
        if (plan.stops.isEmpty()) {
            return RoutePlan.empty();
        }
        Port destination = plan.stops.get(0).port;
        RouteLeg approach = journey(start, boatPosition, destination);
        if (approach == null) {
            return RoutePlan.unavailable("Route unavailable: unknown or disconnected port");
        }
        List<RouteLeg> legs = new ArrayList<>(plan.legs);
        double distance = plan.distance;
        if (!legs.isEmpty() && legs.get(0).to == destination) {
            distance -= legs.remove(0).distance;
        }
        if (boatPosition != null || start != destination) {
            legs.add(0, approach);
            distance += approach.distance;
        }
        List<RouteStop> stops = new ArrayList<>(plan.stops);
        if (stops.get(0).arrival != null) {
            stops.set(0, new RouteStop(destination, stops.get(0).events, approach));
        }
        return new RoutePlan(true, "", distance, legs, stops);
    }

    /** The same map without teleports, for laps where the player stays with the boat. */
    RouteOptimizer sailingOnly() {
        return new RouteOptimizer(graph);
    }

    double sailingTicks(Port from, Port to) {
        return graph.route(from, to).map(RouteLeg::travelTicks).orElse(0d);
    }

    private RouteLeg journey(Port start, WorldPoint boatPosition, Port destination) {
        return (boatPosition == null
                        ? graph.route(start, destination)
                        : graph.routeFromPosition(boatPosition, destination))
                .orElse(null);
    }
}
