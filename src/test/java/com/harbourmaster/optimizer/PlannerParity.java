package com.harbourmaster.optimizer;

import static com.harbourmaster.Fixtures.*;
import static org.junit.Assert.assertFalse;

import com.harbourmaster.data.*;
import com.harbourmaster.model.*;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.*;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

public class PlannerParity {
    private final Random random = new Random(704113);
    private final Port[] ports = {A, B, C, D, E};

    private Port randomPort() {
        return ports[random.nextInt(ports.length)];
    }

    private CourierTask task(int id) {
        return new CourierTask(
                id,
                id,
                "task" + id,
                1,
                randomPort(),
                id,
                "item",
                3,
                100 * (1 + random.nextInt(8)),
                randomPort(),
                randomPort());
    }

    private static void leg(PrintWriter out, RouteLeg leg) {
        if (leg == null) {
            out.print("-");
            return;
        }
        out.print(" " + leg.from + ">" + leg.to + " " + leg.distance);
        for (TravelStep step : leg.steps) {
            out.print(" " + step.kind + " " + step.ticks + " " + step.instruction + " " + step.points);
        }
    }

    private static void dump(PrintWriter out, RoutePlan route) {
        out.print(route.available + " " + route.reason + " " + route.distance);
        for (RouteStop stop : route.stops) {
            out.print(" @" + stop.port);
            leg(out, stop.arrival);
            for (RouteEvent e : stop.events) {
                out.print(" " + e.slot + "/" + e.task.id + "/" + e.action + "/" + e.quantity);
            }
        }
        out.print(" legs:");
        for (RouteLeg leg : route.legs) {
            leg(out, leg);
        }
        out.println();
    }

    @Test
    public void writeRoutes() throws IOException {
        try (PrintWriter out = new PrintWriter("build/planner-routes.txt", "UTF-8")) {
            for (int example = 0; example < 600; example++) {
                writeExample(out, example);
            }
            assertFalse(out.checkError());
        }
    }

    private void writeExample(PrintWriter out, int example) {
        Port start = randomPort();
        boolean atSea = example % 13 == 0;
        WorldPoint position = atSea ? start.navigationLocation : null;
        List<TravelMethod> methods = new ArrayList<>(CharterRoutes.getMethods());
        if (example % 3 != 0) {
            methods.add(new TravelMethod(null, randomPort(), 0, TravelStep.Kind.TELEPORT, "Tele", 1, null));
        }
        if (example % 5 == 0) {
            methods.add(new TravelMethod(null, A, 1, TravelStep.Kind.TELEPORT, "Boat", 1, null));
        }
        List<TravelMethod> summons = example % 4 == 0
                ? List.of()
                : List.of(new TravelMethod(null, A, 1, TravelStep.Kind.SUMMON, "Summon", 2, null));
        TravelContext context = new TravelContext(
                1,
                atSea ? null : example % 3 == 0 ? randomPort() : start,
                BoatSize.SLOOP,
                atSea,
                example % 17 == 0,
                methods,
                summons);
        List<ActiveTask> held = new ArrayList<>();
        int heldCount = random.nextInt(4);
        for (int i = 0; i < heldCount; i++) {
            int taken = random.nextInt(4);
            held.add(new ActiveTask(i, 100 + i, task(100 + i), taken, random.nextInt(taken + 1)));
        }
        List<CourierTask> offers = new ArrayList<>();
        Map<Port, List<CourierTask>> boards = new EnumMap<>(Port.class);
        int n = 1 + random.nextInt(7);
        for (int j = 1; j <= n; j++) {
            CourierTask t = task(j);
            offers.add(t);
            boards.computeIfAbsent(t.board, k -> new ArrayList<>()).add(t);
        }
        CourierTimeModel model = new CourierTimeModel(random.nextInt(500), random.nextInt(3200));
        int slots = random.nextInt(6 - heldCount);
        int reset = 1 + random.nextInt(8);
        Port first = randomPort();
        for (TravelContext c : Arrays.asList(null, context)) {
            RouteOptimizer optimizer = new RouteOptimizer(line(), c);
            CourierCyclePlanner planner = new CourierCyclePlanner(optimizer, model);
            CourierPlan plan = planner.plan(atSea ? null : start, position, held, boards, 99, slots, reset);
            out.print(example + " " + plan.experiencePerHour + " " + plan.courierExperience + " ");
            for (CourierTask t : plan.selectedOffers) {
                out.print(t.id + ",");
            }
            dump(out, plan.route);
            dump(out, optimizer.optimize(start, position, held, first));
            dump(out, optimizer.optimize(start, position, held, null));
            dump(
                    out,
                    optimizer.optimizeWithOffers(
                            start, position, held, offers.subList(0, Math.min(3, n)), slots, reset));
        }
    }
}
