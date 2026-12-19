package com.harbourmaster.data;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.Perspective;
import net.runelite.api.coords.WorldPoint;

public final class SailingMoves {
    public static final double DEFAULT_SPEED = 2.0;
    public static final int HEADINGS = 16;

    public final double speed;
    public final List<Move> moves;
    private final double[][] limits;

    public SailingMoves(double speed) {
        this.speed = speed;
        List<Move> available = new ArrayList<>();
        for (int heading = 0; heading < HEADINGS; heading++) {
            available.add(new Move(heading, speed));
        }
        for (int heading = 0; heading < HEADINGS; heading++) {
            Move full = available.get(heading);
            Move slow = new Move(heading, 1);
            if (slow.dx != full.dx || slow.dy != full.dy) {
                available.add(slow);
            }
        }
        moves = List.copyOf(available);
        limits = velocityLimits();
    }

    public static int heading(int dx, int dy) {
        return Math.floorMod((int) Math.round(Math.atan2(dy, dx) * HEADINGS / (2 * Math.PI)), HEADINGS);
    }

    public static int turnTicks(int from, int to) {
        int difference = Math.abs(to - from);
        // The last heading change happens on the first tick of the next move.
        return Math.max(0, Math.min(difference, HEADINGS - difference) - 1);
    }

    public double travelTicks(List<WorldPoint> points) {
        double ticks = 0;
        int previous = -1;
        for (int i = 1; i < points.size(); i++) {
            WorldPoint from = points.get(i - 1);
            WorldPoint to = points.get(i);
            int dx = to.getX() - from.getX();
            int dy = to.getY() - from.getY();
            if (dx == 0 && dy == 0) {
                continue;
            }
            int heading = heading(dx, dy);
            if (previous != -1) {
                ticks += turnTicks(previous, heading);
            }
            ticks += openWaterTicks(dx, dy);
            previous = heading;
        }
        return ticks;
    }

    /** Minimum time ignoring obstacles and turns, allowing fractional moves. */
    public double openWaterTicks(double dx, double dy) {
        double ticks = 0;
        for (double[] limit : limits) {
            ticks = Math.max(ticks, limit[0] * Math.abs(dx) + limit[1] * Math.abs(dy));
        }
        return ticks;
    }

    private double[][] velocityLimits() {
        // By symmetry we only need the arc from east to north. Rounding can put a heading
        // inside the convex hull of its neighbours, so discard those points first.
        double[][] hull = new double[HEADINGS / 4 + 1][2];
        int count = 0;
        for (int i = 0; i < hull.length; i++) {
            Move move = moves.get(i);
            double x = (double) move.dx / move.ticks;
            double y = (double) move.dy / move.ticks;
            while (count >= 2) {
                double[] a = hull[count - 2];
                double[] b = hull[count - 1];
                if ((b[0] - a[0]) * (y - a[1]) > (b[1] - a[1]) * (x - a[0])) {
                    break;
                }
                count--;
            }
            hull[count][0] = x;
            hull[count][1] = y;
            count++;
        }

        // Scale each edge normal so its projection of any one tick's movement is at most one.
        double[][] normals = new double[count - 1][2];
        for (int i = 0; i < normals.length; i++) {
            double x = hull[i + 1][1] - hull[i][1];
            double y = hull[i][0] - hull[i + 1][0];
            double scale = x * hull[i][0] + y * hull[i][1];
            normals[i][0] = x / scale;
            normals[i][1] = y / scale;
        }
        return normals;
    }

    public static final class Move {
        public final int heading;
        public final int dx;
        public final int dy;
        public final int ticks;

        private Move(int heading, double speed) {
            this.heading = heading;
            int angle = heading * 2048 / HEADINGS;
            int x = quarterTiles(Perspective.COSINE[angle] * speed / 512);
            int y = quarterTiles(Perspective.SINE[angle] * speed / 512);
            // Hold this heading until both coordinates are back on whole tiles.
            int duration = 1;
            while (x * duration % 4 != 0 || y * duration % 4 != 0) {
                duration *= 2;
            }
            ticks = duration;
            dx = x * ticks / 4;
            dy = y * ticks / 4;
        }

        private static int quarterTiles(double localUnits) {
            long magnitude = Math.round(Math.abs(localUnits));
            int quarters = (int) Math.round(magnitude / 32.0);
            return localUnits < 0 ? -quarters : quarters;
        }
    }
}
