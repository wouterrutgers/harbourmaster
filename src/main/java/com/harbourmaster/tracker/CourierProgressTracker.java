package com.harbourmaster.tracker;

import com.harbourmaster.model.ActiveTask;
import com.harbourmaster.model.CourierPlan;
import com.harbourmaster.model.PlanningGoal;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteEvent;
import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.RoutePlan;
import com.harbourmaster.model.RouteStop;
import com.harbourmaster.optimizer.CourierTimeModel;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class CourierProgressTracker {
    private final Set<Integer> deliveries = new HashSet<>();
    private List<ActiveTask> previousTasks = List.of();
    private int previousCompleted;
    private double ticks;
    private int experience;
    private PlanningGoal goal = PlanningGoal.EXPERIENCE;
    private Port currentPort;
    private Port destination;
    private double remainingTicks;

    public void observe(Port dock, List<ActiveTask> tasks, int completed) {
        currentPort = dock;
        if (destination != null && dock == destination) {
            ticks += remainingTicks;
            destination = null;
        }
        if (!tasks.equals(previousTasks) && !deliveries.isEmpty()) {
            int completions = completed - previousCompleted;
            for (ActiveTask previous : previousTasks) {
                if (previous.definition == null || previous.isFinished() || !deliveries.contains(previous.taskId)) {
                    continue;
                }
                ActiveTask current = find(tasks, previous.taskId);
                if (current == null || current.isFinished()) {
                    deliveries.remove(previous.taskId);
                    // A delivery can be paid immediately or remain in its slot until claimed.
                    if (current != null || completions > 0 && dock == previous.definition.delivery) {
                        experience += Math.max(0, goal.reward(previous.definition));
                        ticks++;
                        if (current == null) {
                            completions--;
                        }
                    }
                }
            }
            for (ActiveTask task : tasks) {
                if (!deliveries.contains(task.taskId) || task.definition == null) {
                    continue;
                }
                ActiveTask previous = find(previousTasks, task.taskId);
                if (previous == null) {
                    ticks++;
                }
                if (task.pickupRemaining() == 0 && (previous == null || previous.pickupRemaining() > 0)) {
                    ticks++;
                }
            }
            if (deliveries.isEmpty()) {
                clear();
            }
        }
        previousTasks = tasks;
        previousCompleted = completed;
    }

    private static ActiveTask find(List<ActiveTask> tasks, int id) {
        for (ActiveTask task : tasks) {
            if (task.taskId == id) {
                return task;
            }
        }
        return null;
    }

    public void plan(RoutePlan route) {
        if (!route.available) {
            return;
        }
        deliveries.clear();
        for (RouteStop stop : route.stops) {
            for (RouteEvent event : stop.events) {
                if (event.action == RouteEvent.Action.DELIVER) {
                    deliveries.add(event.task.id);
                }
            }
        }
        if (deliveries.isEmpty()) {
            clear();
        }
    }

    public CourierPlan follow(CourierPlan plan) {
        RoutePlan route = plan.route;
        RouteLeg leg = route.legs.isEmpty() ? null : route.legs.get(0);
        if (leg == null || route.stops.isEmpty() || leg.to != route.stops.get(0).port || leg.to == currentPort) {
            destination = null;
        } else if (leg.to != destination) {
            destination = leg.to;
            remainingTicks = leg.travelTicks();
        } else if (leg.travelTicks() < remainingTicks) {
            // Moving along the same leg transfers time from the estimate to the completed part.
            ticks += remainingTicks - leg.travelTicks();
            remainingTicks = leg.travelTicks();
        }
        return new CourierPlan(
                route,
                plan.selectedOffers,
                plan.courierExperience,
                timeModel().experiencePerHour(route, plan.courierExperience));
    }

    /** Starts a fresh trip when the goal changes, because rewards of different goals cannot be added together. */
    public boolean setGoal(PlanningGoal goal) {
        if (this.goal == goal) {
            return false;
        }
        this.goal = goal;
        clear();
        return true;
    }

    public CourierTimeModel timeModel() {
        return new CourierTimeModel(ticks, experience);
    }

    public void clear() {
        deliveries.clear();
        previousTasks = List.of();
        currentPort = null;
        destination = null;
        ticks = 0;
        experience = 0;
    }
}
