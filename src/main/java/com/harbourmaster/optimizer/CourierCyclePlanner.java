package com.harbourmaster.optimizer;

import com.harbourmaster.model.ActiveTask;
import com.harbourmaster.model.CourierPlan;
import com.harbourmaster.model.CourierTask;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.RoutePlan;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;

public final class CourierCyclePlanner {
    private static final int BUNDLE_SEARCH_WIDTH = 8;
    private static final int MAX_ROUTE_EVENTS = 15;
    private final RouteOptimizer optimizer;
    private final CourierTimeModel timeModel;

    public CourierCyclePlanner(RouteOptimizer optimizer) {
        this(optimizer, new CourierTimeModel(0, 0));
    }

    public CourierCyclePlanner(RouteOptimizer optimizer, CourierTimeModel timeModel) {
        this.optimizer = optimizer;
        this.timeModel = timeModel;
    }

    public CourierPlan plan(
            Port start,
            WorldPoint boatPosition,
            List<ActiveTask> held,
            Map<Port, List<CourierTask>> observedOffers,
            int sailingLevel,
            int freeSlots,
            int tasksUntilReset) {
        CourierPlan best =
                evaluate(start, boatPosition, held, List.of(), freeSlots, tasksUntilReset, Double.POSITIVE_INFINITY);
        if (!best.available) {
            return best;
        }
        int incompleteTasks = 0;
        int heldEvents = 0;
        for (ActiveTask task : held) {
            if (task.isFinished()) {
                continue;
            }
            incompleteTasks++;
            heldEvents += (task.pickupRemaining() > 0 ? 1 : 0) + 1;
        }
        int maximumOffers = (MAX_ROUTE_EVENTS - heldEvents) / 3;
        // Only deliveries before the reset can free slots for these offers.
        maximumOffers = (int) Math.min(maximumOffers, (long) freeSlots + tasksUntilReset - 1);
        if (freeSlots + incompleteTasks == 0 || tasksUntilReset <= 0 || maximumOffers <= 0) {
            return best;
        }
        List<CourierTask> candidates = candidates(held, observedOffers, sailingLevel);
        maximumOffers = Math.min(maximumOffers, candidates.size());
        List<CourierPlan> frontier = new ArrayList<>();
        for (CourierTask task : candidates) {
            CourierPlan plan = evaluate(
                    start, boatPosition, held, List.of(task), freeSlots, tasksUntilReset, Double.POSITIVE_INFINITY);
            if (!plan.available) {
                continue;
            }
            frontier.add(plan);
            if (better(plan, best)) {
                best = plan;
            }
        }
        for (int size = 2; size <= maximumOffers; size++) {
            List<CourierPlan> expanded = new ArrayList<>();
            Set<Set<CourierTask>> visited = new HashSet<>();
            for (CourierPlan partial : frontier) {
                for (CourierTask task : candidates) {
                    if (partial.selectedOffers.contains(task)) {
                        continue;
                    }
                    List<CourierTask> offers = new ArrayList<>(partial.selectedOffers);
                    offers.add(task);
                    if (!visited.add(Set.copyOf(offers))) {
                        continue;
                    }
                    // A partial bundle can still grow. It only has to beat the last
                    // frontier entry, while a final bundle must beat the overall best.
                    double minimumRate = size == maximumOffers
                            ? best.experiencePerHour
                            : expanded.size() == BUNDLE_SEARCH_WIDTH
                                    ? expanded.get(BUNDLE_SEARCH_WIDTH - 1).experiencePerHour
                                    : 0;
                    double budget = timeModel.travelBudget(
                            minimumRate, partial.courierExperience + task.experience, heldEvents + 3 * size);
                    CourierPlan plan = evaluate(start, boatPosition, held, offers, freeSlots, tasksUntilReset, budget);
                    if (!plan.available) {
                        continue;
                    }
                    if (size < maximumOffers) {
                        retain(expanded, plan);
                    }
                    if (better(plan, best)) {
                        best = plan;
                    }
                }
            }
            frontier = expanded;
        }
        return best;
    }

    public CourierPlan relocate(CourierPlan plan, Port start, WorldPoint boatPosition) {
        return withRoute(plan, optimizer.relocate(plan.route, start, boatPosition));
    }

    public CourierPlan withRoute(CourierPlan plan, RoutePlan route) {
        return new CourierPlan(
                route,
                plan.selectedOffers,
                plan.courierExperience,
                timeModel.experiencePerHour(route, plan.courierExperience));
    }

    private CourierPlan evaluate(
            Port start,
            WorldPoint boatPosition,
            List<ActiveTask> held,
            List<CourierTask> offers,
            int freeSlots,
            int tasksUntilReset,
            double budget) {
        RoutePlan route =
                optimizer.optimizeWithOffers(start, boatPosition, held, offers, freeSlots, tasksUntilReset, budget);
        if (!route.available) {
            return new CourierPlan(route, offers, 0, 0);
        }
        int experience = held.stream()
                        .filter(task -> !task.isFinished())
                        .mapToInt(task -> Math.max(0, task.definition.experience))
                        .sum()
                + offers.stream().mapToInt(task -> task.experience).sum();
        return new CourierPlan(route, offers, experience, timeModel.experiencePerHour(route, experience));
    }

    private static List<CourierTask> candidates(
            List<ActiveTask> held, Map<Port, List<CourierTask>> observedOffers, int sailingLevel) {
        Set<Integer> excludedIds = new HashSet<>();
        for (ActiveTask task : held) {
            excludedIds.add(task.taskId);
        }
        List<CourierTask> candidates = new ArrayList<>();
        for (List<CourierTask> offers : observedOffers.values()) {
            for (CourierTask task : offers) {
                if (task.delivery.noticeboardObject < 0
                        || task.experience < 0
                        || task.level > sailingLevel
                        || !excludedIds.add(task.id)) {
                    continue;
                }
                candidates.add(task);
            }
        }
        candidates.sort(Comparator.comparingInt((CourierTask task) -> task.board.ordinal())
                .thenComparingInt(task -> task.id));
        return candidates;
    }

    private static void retain(List<CourierPlan> frontier, CourierPlan plan) {
        int index = 0;
        while (index < frontier.size() && !better(plan, frontier.get(index))) {
            index++;
        }
        if (index < BUNDLE_SEARCH_WIDTH) {
            frontier.add(index, plan);
            if (frontier.size() > BUNDLE_SEARCH_WIDTH) {
                frontier.remove(BUNDLE_SEARCH_WIDTH);
            }
        }
    }

    private static boolean better(CourierPlan candidate, CourierPlan current) {
        if (!candidate.available) {
            return false;
        }
        return candidate.experiencePerHour > current.experiencePerHour
                || (candidate.experiencePerHour == current.experiencePerHour
                        && candidate.courierExperience > current.courierExperience);
    }
}
