package com.harbourmaster.optimizer;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;

// Bundles of the same size share the same legal event sequences, regardless of ports.
// Each task is one mixed-radix digit counting its completed events. Event masks use
// the planner's event order (at most 15 events), including a sentinel for the start.
final class RouteStates {
    private final List<Integer> lengths;
    private final int freeSlots;
    private final int tasksUntilReset;
    private final int initialCargo;
    final int[] increments;
    final int[] next;
    final int[] previous;
    final boolean[] loaded;

    RouteStates(List<Integer> lengths, int freeSlots, int tasksUntilReset, int initialCargo) {
        this.lengths = List.copyOf(lengths);
        this.freeSlots = freeSlots;
        this.tasksUntilReset = tasksUntilReset;
        this.initialCargo = initialCargo;
        int count = lengths.stream().mapToInt(Integer::intValue).sum();
        increments = new int[count];
        int states = 1;
        int offset = 0;
        for (int length : lengths) {
            Arrays.fill(increments, offset, offset + length, states);
            states *= length + 1;
            offset += length;
        }
        next = new int[states];
        previous = new int[states];
        loaded = new boolean[states];
        previous[0] = 1 << count;
        for (int state = 0; state < states - 1; state++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new CancellationException("Courier plan cancelled");
            }
            if (previous[state] != 0) {
                expand(state);
            }
        }
    }

    boolean matches(List<Integer> lengths, int freeSlots, int tasksUntilReset, int initialCargo) {
        return this.freeSlots == freeSlots
                && this.tasksUntilReset == tasksUntilReset
                && this.initialCargo == initialCargo
                && this.lengths.equals(lengths);
    }

    private void expand(int state) {
        int slots = freeSlots;
        int completed = 0;
        int accepts = 0;
        int offset = 0;
        for (int length : lengths) {
            int progress = state / increments[offset] % (length + 1);
            // Offers have accept, pickup, delivery. Held tasks have only the last one or two.
            boolean offer = length == 3;
            if (offer && progress > 0) {
                slots--;
            }
            if (progress == length) {
                completed++;
                slots++;
            } else if (offer && progress == 0) {
                accepts |= 1 << offset;
            } else {
                next[state] |= 1 << (offset + progress);
                // A lone board check has no pickup. Cargo already aboard is recorded in initialCargo.
                loaded[state] |= (progress > 0 && progress == length - 1) || (initialCargo & (1 << offset)) != 0;
            }
            offset += length;
        }
        if (slots > 0 && completed < tasksUntilReset) {
            next[state] |= accepts;
        }
        for (int remaining = next[state]; remaining != 0; remaining &= remaining - 1) {
            int event = Integer.numberOfTrailingZeros(remaining);
            previous[state + increments[event]] |= 1 << event;
        }
    }
}
