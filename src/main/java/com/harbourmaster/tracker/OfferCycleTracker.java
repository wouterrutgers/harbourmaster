package com.harbourmaster.tracker;

import com.harbourmaster.model.CourierTask;
import com.harbourmaster.model.Port;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class OfferCycleTracker {
    private static final int TASKS_PER_OFFER_CYCLE = 8;
    private final Map<Port, List<CourierTask>> offersByPort = new EnumMap<>(Port.class);
    private final Set<Integer> ignoredOfferIds = new HashSet<>();
    private int previousCompletedTasks = -1;
    private long resetDay = Long.MIN_VALUE;

    public void observe(int completedTasks, Port port, List<CourierTask> offers) {
        observe(completedTasks, port, offers, resetDay(Instant.now()));
    }

    public static long resetDay(Instant instant) {
        return LocalDate.ofInstant(instant, ZoneOffset.UTC).toEpochDay();
    }

    public void observe(int completedTasks, Port port, List<CourierTask> offers, long currentResetDay) {
        if (completedTasks / TASKS_PER_OFFER_CYCLE != previousCompletedTasks / TASKS_PER_OFFER_CYCLE
                || completedTasks < previousCompletedTasks
                || resetDay != currentResetDay) {
            clear();
        }
        previousCompletedTasks = completedTasks;
        resetDay = currentResetDay;
        if (port != null) {
            offersByPort.put(port, List.copyOf(offers));
        }
    }

    public Map<Port, List<CourierTask>> offers() {
        if (ignoredOfferIds.isEmpty()) {
            return Map.copyOf(offersByPort);
        }
        Map<Port, List<CourierTask>> eligibleOffers = new EnumMap<>(Port.class);
        offersByPort.forEach((port, offers) -> eligibleOffers.put(
                port, offers.stream().filter(offer -> !isIgnored(offer)).collect(Collectors.toUnmodifiableList())));
        return Map.copyOf(eligibleOffers);
    }

    public boolean isIgnored(CourierTask offer) {
        return ignoredOfferIds.contains(offer.id);
    }

    public void setIgnored(CourierTask offer, boolean ignored) {
        if (ignored) {
            ignoredOfferIds.add(offer.id);
        } else {
            ignoredOfferIds.remove(offer.id);
        }
    }

    public boolean hasObservedOffers(Port port) {
        return offersByPort.containsKey(port);
    }

    /** Asks for a board to be read again, for boards that replace completed tasks before the reset. */
    public void forget(Port port) {
        offersByPort.remove(port);
    }

    public int tasksUntilReset() {
        return TASKS_PER_OFFER_CYCLE - previousCompletedTasks % TASKS_PER_OFFER_CYCLE;
    }

    public void clear() {
        offersByPort.clear();
        ignoredOfferIds.clear();
        previousCompletedTasks = -1;
        resetDay = Long.MIN_VALUE;
    }
}
