package com.harbourmaster.model;

import java.util.List;
import java.util.Objects;
import net.runelite.api.coords.WorldPoint;

public final class TravelMethod {
    public final Port origin;
    public final Port destination;
    public final int boat;
    public final TravelStep.Kind kind;
    public final String instruction;
    public final double ticks;
    public final double walkingTicks;
    public final WorldPoint arrival;

    public TravelMethod(
            Port origin,
            Port destination,
            int boat,
            TravelStep.Kind kind,
            String instruction,
            double ticks,
            WorldPoint arrival) {
        this(
                origin,
                destination,
                boat,
                kind,
                instruction,
                ticks,
                arrival,
                arrival == null ? 0 : arrival.distanceTo2D(destination.navigationLocation) / 2.0 + 2);
    }

    public TravelMethod(
            Port origin,
            Port destination,
            int boat,
            TravelStep.Kind kind,
            String instruction,
            double ticks,
            WorldPoint arrival,
            double walkingTicks) {
        this.origin = origin;
        this.destination = destination;
        this.boat = boat;
        this.kind = kind;
        this.instruction = instruction;
        this.ticks = ticks;
        this.walkingTicks = walkingTicks;
        this.arrival = arrival;
    }

    public TravelStep step(Port to) {
        return new TravelStep(kind, instruction, ticks, List.of(arrival == null ? to.navigationLocation : arrival), to);
    }

    public RouteLeg leg(Port from, Port to) {
        TravelStep transport = step(to);
        if (arrival == null || kind.movesBoatToDock()) {
            return new RouteLeg(from, to, 0, List.of(), List.of(transport));
        }
        // Dock walks are estimates, not collision checked walking paths.
        TravelStep walk = new TravelStep(
                TravelStep.Kind.WALK, "Go to " + to.name + " dock", walkingTicks, List.of(to.navigationLocation), to);
        return new RouteLeg(from, to, 0, List.of(), List.of(transport, walk));
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof TravelMethod)) {
            return false;
        }
        TravelMethod method = (TravelMethod) other;
        return origin == method.origin
                && destination == method.destination
                && boat == method.boat
                && kind == method.kind
                && ticks == method.ticks
                && walkingTicks == method.walkingTicks
                && instruction.equals(method.instruction)
                && Objects.equals(arrival, method.arrival);
    }

    @Override
    public int hashCode() {
        return Objects.hash(origin, destination, boat, kind, instruction, ticks, walkingTicks, arrival);
    }
}
