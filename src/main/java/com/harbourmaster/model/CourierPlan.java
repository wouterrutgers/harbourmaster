package com.harbourmaster.model;

import java.util.List;

public final class CourierPlan {
    public final boolean available;
    public final RoutePlan route;
    public final List<CourierTask> selectedOffers;
    // Holds the scaled Soup chance instead of XP when hunting for the pet. See PlanningGoal.
    public final int courierExperience;
    public final double experiencePerHour;

    public CourierPlan(
            RoutePlan route, List<CourierTask> selectedOffers, int courierExperience, double experiencePerHour) {
        this.available = route.available;
        this.route = route;
        this.selectedOffers = List.copyOf(selectedOffers);
        this.courierExperience = courierExperience;
        this.experiencePerHour = experiencePerHour;
    }
}
