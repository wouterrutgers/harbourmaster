package com.harbourmaster.optimizer;

import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.RoutePlan;
import com.harbourmaster.model.RouteStop;

public final class CourierTimeModel {
    private static final double TICKS_PER_HOUR = 6000;

    private final double elapsedTicks;
    private final int earnedExperience;

    public CourierTimeModel(double elapsedTicks, int earnedExperience) {
        this.elapsedTicks = elapsedTicks;
        this.earnedExperience = earnedExperience;
    }

    public double experiencePerHour(RoutePlan route, int experience) {
        if (!route.available || route.stops.isEmpty()) {
            return 0;
        }

        double ticks = elapsedTicks
                + route.legs.stream().mapToDouble(CourierTimeModel::travelTicks).sum();
        for (RouteStop stop : route.stops) {
            ticks += stop.events.size();
        }
        return ticks <= 0 ? 0 : (earnedExperience + experience) * TICKS_PER_HOUR / ticks;
    }

    static double travelTicks(RouteLeg leg) {
        return leg.travelTicks();
    }
}
