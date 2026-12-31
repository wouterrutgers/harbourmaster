package com.harbourmaster.model;

import com.harbourmaster.data.BoatSize;
import java.util.List;
import java.util.Objects;

public final class TravelContext {
    public final int boat;
    public final Port boatPort;
    public final BoatSize boatSize;
    public final boolean aboard;
    public final boolean carryingCargo;
    public final List<TravelMethod> methods;
    public final TravelMethod boatMove;

    public TravelContext(
            int boat,
            Port boatPort,
            BoatSize boatSize,
            boolean aboard,
            boolean carryingCargo,
            List<TravelMethod> methods,
            TravelMethod boatMove) {
        this.boat = boat;
        this.boatPort = boatPort;
        this.boatSize = boatSize;
        this.aboard = aboard;
        this.carryingCargo = carryingCargo;
        this.methods = List.copyOf(methods);
        this.boatMove = boatMove;
    }

    public boolean canMoveBoatTo(Port port) {
        return boatMove != null && (boatMove.kind == TravelStep.Kind.SUMMON || port.hasShipwright());
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof TravelContext)) {
            return false;
        }
        TravelContext context = (TravelContext) other;
        return boat == context.boat
                && boatPort == context.boatPort
                && boatSize == context.boatSize
                && aboard == context.aboard
                && carryingCargo == context.carryingCargo
                && methods.equals(context.methods)
                && Objects.equals(boatMove, context.boatMove);
    }

    @Override
    public int hashCode() {
        return Objects.hash(boat, boatPort, boatSize, aboard, carryingCargo, methods, boatMove);
    }
}
