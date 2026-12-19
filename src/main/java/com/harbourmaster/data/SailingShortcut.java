package com.harbourmaster.data;

import java.util.List;
import net.runelite.api.coords.WorldPoint;

public final class SailingShortcut {
    // Portal centres checked against OpenRS2 cache 2720. Exit positions from
    // https://github.com/NathanVegetable/barracuda-trial (GwenithGlideRoutes).
    // These directed exits also work outside a trial. Headings use east = 0, north = 4.
    static final SailingShortcut BLACK =
            new SailingShortcut("Black portal", new WorldPoint(2105, 3424, 0), 12, new WorldPoint(2198, 3584, 0), 8);
    public static final List<SailingShortcut> GWENITH = List.of(
            BLACK,
            new SailingShortcut(
                    "Light blue portal", new WorldPoint(2142, 3582, 0), 8, new WorldPoint(2137, 3253, 0), 4));

    public final String name;
    public final WorldPoint entrance;
    public final int entryHeading;
    public final WorldPoint exit;
    public final int exitHeading;

    public SailingShortcut(String name, WorldPoint entrance, int entryHeading, WorldPoint exit, int exitHeading) {
        this.name = name;
        this.entrance = entrance;
        this.entryHeading = entryHeading;
        this.exit = exit;
        this.exitHeading = exitHeading;
    }

    public WorldPoint approach(BoatSize boatSize) {
        return offset(entrance, entryHeading, -(boatSize.length / 2 + 4));
    }

    public WorldPoint departure(BoatSize boatSize) {
        return offset(exit, exitHeading, boatSize.length / 2 + 4);
    }

    private static WorldPoint offset(WorldPoint point, int heading, int tiles) {
        double angle = heading * 2 * Math.PI / SailingMoves.HEADINGS;
        return new WorldPoint(
                point.getX() + (int) Math.round(Math.cos(angle) * tiles),
                point.getY() + (int) Math.round(Math.sin(angle) * tiles),
                0);
    }
}
