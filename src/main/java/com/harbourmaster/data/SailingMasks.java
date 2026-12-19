package com.harbourmaster.data;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

final class SailingMasks {
    private static final double HEADING_ANGLE = Math.PI / 8;
    private static final int TURN_STEPS = (int) Math.ceil(Math.toDegrees(HEADING_ANGLE));
    private static final double EPSILON = 1e-9;

    private SailingMasks() {}

    static Offset[] move(BoatSize size, int heading, int dx, int dy) {
        return mask(size, heading, dx, dy, 0);
    }

    static Offset[] turn(BoatSize size, int heading) {
        return mask(size, heading, 0, 0, TURN_STEPS);
    }

    private static Offset[] mask(BoatSize size, int heading, int dx, int dy, int steps) {
        double radius = Math.hypot(size.length, size.width) / 2;
        double angleStep = steps == 0 ? 0 : HEADING_ANGLE / steps;
        // Cover the motion of the furthest corner between sampled angles.
        double margin = radius * angleStep / 2;
        double halfLength = size.length / 2.0 + margin;
        double halfWidth = size.width / 2.0 + margin;
        int extent = (int) Math.ceil(radius + margin + 1);
        int minX = Math.min(0, dx) - extent;
        int minY = Math.min(0, dy) - extent;
        int maxX = Math.max(0, dx) + extent;
        int maxY = Math.max(0, dy) + extent;
        BitSet covered = new BitSet();
        List<Offset> offsets = new ArrayList<>();
        for (int step = 0; step <= steps; step++) {
            double angle = heading * HEADING_ANGLE + step * angleStep;
            double cosine = Math.cos(angle);
            double sine = Math.sin(angle);
            double along = dx * cosine + dy * sine;
            double across = -dx * sine + dy * cosine;

            // Project the hull, the entire move and a tile onto each separating axis.
            double tileExtent = (Math.abs(cosine) + Math.abs(sine)) / 2;
            double lengthLimit = halfLength + Math.abs(along) / 2 + tileExtent;
            double widthLimit = halfWidth + Math.abs(across) / 2 + tileExtent;
            double xLimit = halfLength * Math.abs(cosine) + halfWidth * Math.abs(sine) + (Math.abs(dx) + 1) / 2.0;
            double yLimit = halfLength * Math.abs(sine) + halfWidth * Math.abs(cosine) + (Math.abs(dy) + 1) / 2.0;
            // Rounding can make the move oblique to the hull, adding a fifth axis perpendicular to the move.
            double normalLimit =
                    halfLength * Math.abs(across) + halfWidth * Math.abs(along) + (Math.abs(dx) + Math.abs(dy)) / 2.0;
            int tile = 0;
            for (int horizontal = minX; horizontal <= maxX; horizontal++) {
                double x = horizontal - dx / 2.0;
                for (int vertical = minY; vertical <= maxY; vertical++, tile++) {
                    double y = vertical - dy / 2.0;
                    if (!covered.get(tile)
                            && Math.abs(x) < xLimit - EPSILON
                            && Math.abs(y) < yLimit - EPSILON
                            && Math.abs(x * cosine + y * sine) < lengthLimit - EPSILON
                            && Math.abs(-x * sine + y * cosine) < widthLimit - EPSILON
                            && (dx == 0 && dy == 0 || Math.abs(dx * y - dy * x) < normalLimit - EPSILON)) {
                        covered.set(tile);
                        offsets.add(new Offset(horizontal, vertical));
                    }
                }
            }
        }
        return offsets.toArray(new Offset[0]);
    }

    static final class Offset {
        final int horizontal;
        final int vertical;

        private Offset(int horizontal, int vertical) {
            this.horizontal = horizontal;
            this.vertical = vertical;
        }
    }
}
