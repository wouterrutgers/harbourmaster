package com.harbourmaster.model;

public enum SoupHuntMode {
    OFF("Courier XP"),
    EASY("Soup: Maximum Chill"),
    FASTEST("Soup: Maximum Efficiency");

    private final String label;

    SoupHuntMode(String label) {
        this.label = label;
    }

    public boolean isHunting() {
        return this != OFF;
    }

    public PlanningGoal goal(int sailingLevel, boolean childrenOfTheSun) {
        if (this != FASTEST) {
            return this == OFF ? PlanningGoal.EXPERIENCE : PlanningGoal.SOUP_EASY;
        }
        if (sailingLevel >= 46 && childrenOfTheSun) {
            return PlanningGoal.SOUP_FASTEST;
        }
        return sailingLevel >= 28 ? PlanningGoal.SOUP_ARDOUGNE : PlanningGoal.SOUP_EASY;
    }

    @Override
    public String toString() {
        return label;
    }
}
