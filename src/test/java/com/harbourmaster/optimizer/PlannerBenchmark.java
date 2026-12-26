package com.harbourmaster.optimizer;

import static com.harbourmaster.model.Port.*;
import static org.junit.Assert.*;

import com.harbourmaster.data.*;
import com.harbourmaster.model.*;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.stream.Collectors;
import net.runelite.http.api.RuneLiteAPI;
import org.junit.Test;

public class PlannerBenchmark {
    private static final ThreadMXBean ALLOCATIONS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final List<CourierTask> OFFERS = List.of(
            offer(1, PORT_SARIM, PORT_SARIM, BRIMHAVEN, 700),
            offer(2, PORT_SARIM, MUSA_POINT, CATHERBY, 820),
            offer(3, PORT_SARIM, PORT_SARIM, ALDARIN, 1660),
            offer(4, PORT_SARIM, BRIMHAVEN, PORT_KHAZARD, 780),
            offer(5, CATHERBY, CATHERBY, PORT_SARIM, 960),
            offer(6, CATHERBY, CATHERBY, PORT_TYRAS, 1530),
            offer(7, CATHERBY, ARDOUGNE, MUSA_POINT, 790),
            offer(8, CATHERBY, BRIMHAVEN, ALDARIN, 1210),
            offer(9, ALDARIN, ALDARIN, PRIFDDINAS, 1610),
            offer(10, PRIFDDINAS, PRIFDDINAS, LUNAR_ISLE, 1850),
            offer(11, PORT_ROBERTS, PORT_ROBERTS, LUNAR_ISLE, 1900),
            offer(12, PORT_TYRAS, PORT_TYRAS, LUNAR_ISLE, 1770));

    private static CourierTask offer(int id, Port board, Port pickup, Port delivery, int xp) {
        return new CourierTask(id, id, "Task " + id, 1, board, id, "Cargo", 3, xp, pickup, delivery);
    }

    @Test
    public void measurePlanning() {
        PortGraph graph = new PortGraph((from, to, size) -> {
            throw new AssertionError("Missing precomputed route from " + from + " to " + to);
        });
        SailingRouteCache.load(BoatSize.SLOOP, RuneLiteAPI.GSON).applyTo(graph);
        List<TravelMethod> methods = new ArrayList<>(CharterRoutes.getMethods());
        methods.add(new TravelMethod(null, ALDARIN, 0, TravelStep.Kind.TELEPORT, "Teleport", 5, null));
        TravelMethod summon = new TravelMethod(null, PORT_SARIM, 1, TravelStep.Kind.SUMMON, "Summon", 5, null);
        TravelContext travel = new TravelContext(1, PORT_SARIM, BoatSize.SLOOP, false, false, methods, List.of(summon));

        for (TravelContext context : Arrays.asList(null, travel)) {
            measure(graph, context, 4, 3, 8);
            measure(graph, context, 12, 3, 8);
            measure(graph, context, 12, 1, 2);
        }
    }

    private static void measure(PortGraph graph, TravelContext travel, int count, int slots, int reset) {
        Map<Port, List<CourierTask>> offers =
                OFFERS.subList(0, count).stream().collect(Collectors.groupingBy(task -> task.board));
        int warmup = Integer.getInteger("warmup", 20);
        int samples = Integer.getInteger("samples", 100);
        assertTrue(warmup > 0 && samples > 0);
        assertTrue(ALLOCATIONS.isThreadAllocatedMemoryEnabled());
        long[] times = new long[samples];
        long bytes = 0;
        long thread = Thread.currentThread().getId();
        String result = null;
        long warmUntil = System.nanoTime() + 2_000_000_000L;
        int measured = 0;
        for (int i = 0; measured < samples; i++) {
            boolean warmed = i >= warmup && System.nanoTime() >= warmUntil;
            PortGraph snapshot = graph.detachedSnapshot(null);
            long before = ALLOCATIONS.getThreadAllocatedBytes(thread);
            long start = System.nanoTime();
            CourierPlan plan = new CourierCyclePlanner(new RouteOptimizer(snapshot, travel))
                    .plan(PORT_SARIM, null, List.of(), offers, 99, slots, reset);
            long elapsed = System.nanoTime() - start;
            if (warmed) {
                times[measured++] = elapsed;
                bytes += ALLOCATIONS.getThreadAllocatedBytes(thread) - before;
            }
            assertTrue(plan.available);
            assertFalse(plan.selectedOffers.isEmpty());
            String signature = plan.selectedOffers.stream().map(task -> task.id).collect(Collectors.toList()) + " "
                    + plan.experiencePerHour + " " + plan.route.distance;
            if (result == null) {
                result = signature;
            }
            assertEquals(result, signature);
        }
        Arrays.sort(times);
        System.out.printf(
                Locale.ROOT,
                "%s offers=%d slots=%d reset=%d n=%d p50=%.3f ms p90=%.3f ms mean=%.1f KiB result=%s%n",
                travel == null ? "sail" : "travel",
                count,
                slots,
                reset,
                samples,
                times[(samples - 1) / 2] / 1e6,
                times[(int) Math.ceil(0.9 * samples) - 1] / 1e6,
                bytes / (1024.0 * samples),
                result);
    }
}
