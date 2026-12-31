package com.harbourmaster.model;

/** Only the level 1 and level 99 rates are published. Rates in between are assumed linear. */
public final class SoupChance {
    static final double REWARD_SCALE = 1_000_000_000;
    private static final double LEVEL_1_RATE = 6000;
    private static final double LEVEL_99_RATE = 3150;

    private SoupChance() {}

    public static double perTask(int level) {
        int bounded = Math.max(1, Math.min(99, level));
        return 1 / (LEVEL_1_RATE - (bounded - 1) * (LEVEL_1_RATE - LEVEL_99_RATE) / 98);
    }
}
