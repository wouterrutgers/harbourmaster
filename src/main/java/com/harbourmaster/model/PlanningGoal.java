package com.harbourmaster.model;

public enum PlanningGoal {
    EXPERIENCE,
    SOUP_EASY,
    /** Aldarin and Sunset Coast tasks, with Sarim and Pandemonium tasks to reach the next offer reset. */
    SOUP_FASTEST,
    /** Tasks between Ardougne and Brimhaven or Port Khazard, with the same filler, for players without Aldarin. */
    SOUP_ARDOUGNE;

    public Port board() {
        switch (this) {
            case SOUP_FASTEST:
                return Port.ALDARIN;
            case SOUP_ARDOUGNE:
                return Port.ARDOUGNE;
            default:
                return null;
        }
    }

    public boolean hunts(Port port) {
        switch (this) {
            case SOUP_FASTEST:
                return port == Port.ALDARIN || port == Port.SUNSET_COAST;
            case SOUP_ARDOUGNE:
                return port == Port.ARDOUGNE || port == Port.BRIMHAVEN || port == Port.PORT_KHAZARD;
            default:
                return false;
        }
    }

    public boolean skipsBoard(Port other, boolean boardCheckPending, long unfinishedTasks, int tasksUntilReset) {
        if (this == SOUP_EASY) {
            return other != Port.PORT_SARIM && other != Port.PANDEMONIUM;
        }
        return board() != null && other != board() && (boardCheckPending || unfinishedTasks >= tasksUntilReset);
    }

    public int reward(CourierTask task) {
        return this == EXPERIENCE
                ? task.experience
                : (int) Math.round(SoupChance.perTask(task.level) * SoupChance.REWARD_SCALE);
    }

    public boolean accepts(CourierTask task) {
        switch (this) {
            case SOUP_EASY:
                return isSarimPandemonium(task);
            case SOUP_FASTEST:
                return isSarimPandemonium(task) || isAldarinSunset(task);
            case SOUP_ARDOUGNE:
                return isSarimPandemonium(task) || isArdougne(task);
            default:
                // Tasks without a known reward cannot be compared, and a port without a board ends a chain of tasks.
                return task.experience >= 0 && task.delivery.noticeboardObject >= 0;
        }
    }

    public static boolean isSarimPandemonium(CourierTask task) {
        return isBetween(task, Port.PORT_SARIM, Port.PANDEMONIUM);
    }

    private static boolean isAldarinSunset(CourierTask task) {
        return isBetween(task, Port.ALDARIN, Port.SUNSET_COAST);
    }

    private static boolean isArdougne(CourierTask task) {
        return isBetween(task, Port.ARDOUGNE, Port.BRIMHAVEN) || isBetween(task, Port.ARDOUGNE, Port.PORT_KHAZARD);
    }

    private static boolean isBetween(CourierTask task, Port first, Port second) {
        return (task.board == first || task.board == second)
                && (task.pickup == first && task.delivery == second || task.pickup == second && task.delivery == first);
    }
}
