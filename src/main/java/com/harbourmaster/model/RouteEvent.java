package com.harbourmaster.model;

public final class RouteEvent {
    public final int slot;
    public final CourierTask task;
    public final Action action;
    public final Port port;
    public final int quantity;

    public RouteEvent(int slot, CourierTask task, Action action, Port port, int quantity) {
        this.slot = slot;
        this.task = task;
        this.action = action;
        this.port = port;
        this.quantity = quantity;
    }

    public enum Action {
        ACCEPT,
        CHECK,
        PICKUP,
        DELIVER
    }

    /** Whether only the player has to be at the port, not the boat. */
    public boolean visitsBoard() {
        return action == Action.ACCEPT || action == Action.CHECK;
    }

    public String description() {
        if (action == Action.CHECK) {
            return "Check the " + port.name + " noticeboard";
        }
        if (action == Action.ACCEPT) {
            return "Accept " + task.name;
        }
        return (action == Action.PICKUP ? "Pick up " : "Deliver ") + quantity + " × " + task.itemName;
    }
}
