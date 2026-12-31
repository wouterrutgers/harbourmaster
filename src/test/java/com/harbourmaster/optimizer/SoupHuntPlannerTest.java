package com.harbourmaster.optimizer;

import static org.junit.Assert.*;

import com.harbourmaster.data.BoatSize;
import com.harbourmaster.data.PortGraph;
import com.harbourmaster.data.PortTaskCatalog;
import com.harbourmaster.data.SailingRouteCache;
import com.harbourmaster.model.ActiveTask;
import com.harbourmaster.model.CourierPlan;
import com.harbourmaster.model.CourierTask;
import com.harbourmaster.model.PlanningGoal;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.SoupChance;
import com.harbourmaster.model.SoupHuntMode;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.runelite.http.api.RuneLiteAPI;
import org.junit.Test;

public class SoupHuntPlannerTest {
    private static final Port SARIM = Port.PORT_SARIM;
    private static final Port PANDEMONIUM = Port.PANDEMONIUM;
    private static final Port ALDARIN = Port.ALDARIN;
    private static final Port SUNSET = Port.SUNSET_COAST;

    private final Map<Integer, CourierTask> tasks = new HashMap<>();
    private final CourierTask platebodies = task(1, 1, SARIM, SARIM, PANDEMONIUM, 1, 78);
    private final CourierTask battleaxes = task(2, 1, SARIM, SARIM, PANDEMONIUM, 1, 78);
    private final CourierTask spices = task(3, 1, SARIM, PANDEMONIUM, SARIM, 1, 155);
    private final CourierTask jewellery = task(4, 1, PANDEMONIUM, PANDEMONIUM, SARIM, 1, 78);
    private final CourierTask fish = task(5, 1, PANDEMONIUM, PANDEMONIUM, SARIM, 1, 78);
    private final CourierTask steelBars = task(6, 1, PANDEMONIUM, SARIM, PANDEMONIUM, 1, 155);
    private final CourierTask beer = task(7, 46, ALDARIN, ALDARIN, SUNSET, 2, 212);
    private final CourierTask furs = task(8, 46, ALDARIN, SUNSET, ALDARIN, 2, 424);
    private final CourierTask wine = task(9, 50, ALDARIN, ALDARIN, SUNSET, 4, 347);
    private final CourierTask potions = task(10, 80, Port.LUNAR_ISLE, ALDARIN, Port.LUNAR_ISLE, 8, 12671);
    private final CourierTask bananas = task(11, 10, SARIM, SARIM, Port.MUSA_POINT, 1, 7900);

    private final Set<CourierTask> ignored = new HashSet<>();

    @Test
    public void fastestHuntsTheBestRouteThePlayerCanUse() {
        assertEquals(PlanningGoal.SOUP_FASTEST, SoupHuntMode.FASTEST.goal(46, true));
        assertEquals(PlanningGoal.SOUP_ARDOUGNE, SoupHuntMode.FASTEST.goal(45, true));
        assertEquals(PlanningGoal.SOUP_ARDOUGNE, SoupHuntMode.FASTEST.goal(99, false));
        assertEquals(PlanningGoal.SOUP_EASY, SoupHuntMode.FASTEST.goal(27, false));
        assertEquals(PlanningGoal.SOUP_EASY, SoupHuntMode.EASY.goal(99, true));
    }

    @Test
    public void ardougneHuntTakesItsOwnRoutesAndNotAldarin() {
        CourierTask brimhaven = task(20, 28, Port.ARDOUGNE, Port.ARDOUGNE, Port.BRIMHAVEN, 1, 63);
        CourierTask khazard = task(21, 30, Port.ARDOUGNE, Port.PORT_KHAZARD, Port.ARDOUGNE, 1, 140);

        assertTrue(PlanningGoal.SOUP_ARDOUGNE.accepts(brimhaven));
        assertTrue(PlanningGoal.SOUP_ARDOUGNE.accepts(khazard));
        assertFalse(PlanningGoal.SOUP_ARDOUGNE.accepts(beer));
        assertFalse(PlanningGoal.SOUP_FASTEST.accepts(brimhaven));
    }

    @Test
    public void unreadBoardsLeaveOutIgnoredOffers() throws ReflectiveOperationException {
        ignored.add(platebodies);
        CourierPlan plan = plan(PlanningGoal.SOUP_EASY, SARIM, Map.of());

        assertFalse(plan.selectedOffers.contains(platebodies));
    }

    @Test
    public void publishedRatesAreTheEndsOfTheScale() {
        assertEquals(1 / 6000d, SoupChance.perTask(1), 1e-12);
        assertEquals(1 / 3150d, SoupChance.perTask(99), 1e-12);
        assertEquals(1 / 3993.4, SoupChance.perTask(70), 1e-8);
    }

    @Test
    public void easyTakesEveryTaskOnTheRouteAndNothingElse() throws ReflectiveOperationException {
        CourierPlan plan =
                plan(PlanningGoal.SOUP_EASY, SARIM, Map.of(SARIM, List.of(platebodies, battleaxes, bananas)));

        // The unread Pandemonium board supplies the way back.
        assertEquals(Set.of(platebodies, battleaxes, jewellery, fish), Set.copyOf(plan.selectedOffers));
        assertEquals(
                Set.of(platebodies, battleaxes),
                plan.route.nextActions().stream().map(event -> event.task).collect(Collectors.toSet()));
    }

    @Test
    public void easyIgnoresAldarin() throws ReflectiveOperationException {
        CourierPlan plan = plan(PlanningGoal.SOUP_EASY, ALDARIN, Map.of(ALDARIN, List.of(beer, furs, wine)));

        assertTrue(plan.selectedOffers.stream().allMatch(PlanningGoal::isSarimPandemonium));
        assertFalse(plan.selectedOffers.isEmpty());
    }

    @Test
    public void fastestTakesAllAldarinAndSunsetTasksWhenThere() throws ReflectiveOperationException {
        CourierPlan plan = plan(
                PlanningGoal.SOUP_FASTEST,
                ALDARIN,
                Map.of(ALDARIN, List.of(beer, furs, wine), Port.LUNAR_ISLE, List.of(potions)));

        assertEquals(Set.of(beer, furs, wine), Set.copyOf(plan.selectedOffers));
        assertEquals(SUNSET, plan.route.stops.get(1).port);
    }

    @Test
    public void fastestFallsBackToSarimWhenAldarinIsDry() throws ReflectiveOperationException {
        CourierPlan plan = plan(PlanningGoal.SOUP_FASTEST, ALDARIN, Map.of(ALDARIN, List.of(potions)));

        assertFalse(plan.selectedOffers.isEmpty());
        assertTrue(plan.selectedOffers.stream().allMatch(PlanningGoal::isSarimPandemonium));
    }

    @Test
    public void boardCheckLeadsToAldarinWithoutAnyTask() {
        CourierPlan plan = new CourierCyclePlanner(optimizer(), new CourierTimeModel(0, 0), PlanningGoal.SOUP_FASTEST)
                .checkBoard(SUNSET, null);

        assertTrue(plan.route.checksBoard());
        assertEquals(ALDARIN, plan.route.stops.get(0).port);
        assertEquals(
                "Check the Aldarin noticeboard", plan.route.nextActions().get(0).description());
    }

    @Test
    public void fastestTakesNoMoreFillerThanTheResetNeeds() throws ReflectiveOperationException {
        Map<Port, List<CourierTask>> board = Map.of(SARIM, List.of(platebodies, battleaxes, spices));
        List<ActiveTask> held = List.of(new ActiveTask(1, jewellery.id, jewellery, 0, 0));

        assertEquals(
                2,
                plan(PlanningGoal.SOUP_FASTEST, SARIM, board, List.of(), 2)
                        .selectedOffers
                        .size());
        assertTrue(plan(PlanningGoal.SOUP_FASTEST, SARIM, board, held, 1)
                .selectedOffers
                .isEmpty());
        // Easy repeats the same tasks after a reset, so extra ones are not wasted.
        assertTrue(plan(PlanningGoal.SOUP_EASY, SARIM, board, held, 1)
                        .selectedOffers
                        .size()
                > 0);
    }

    @Test
    public void huntingSkipsBoardsItWouldTakeNothingFrom() {
        assertTrue(PlanningGoal.SOUP_FASTEST.skipsBoard(SARIM, true, 0, 8));
        assertTrue(PlanningGoal.SOUP_ARDOUGNE.skipsBoard(PANDEMONIUM, false, 2, 2));
        assertFalse(PlanningGoal.SOUP_FASTEST.skipsBoard(SARIM, false, 0, 8));
        assertFalse(PlanningGoal.SOUP_FASTEST.skipsBoard(ALDARIN, true, 2, 2));
        assertFalse(PlanningGoal.SOUP_ARDOUGNE.skipsBoard(Port.ARDOUGNE, true, 2, 2));
        assertFalse(PlanningGoal.SOUP_EASY.skipsBoard(SARIM, true, 2, 2));
    }

    @Test
    public void boardIsOnlyWorthALongTripWhenEnoughLapsFollow() {
        CourierCyclePlanner planner =
                new CourierCyclePlanner(optimizer(), new CourierTimeModel(0, 0), PlanningGoal.SOUP_FASTEST);
        List<CourierTask> hunted = List.of(beer, wine, furs);
        List<CourierTask> filler = List.of(platebodies, battleaxes, jewellery, fish);

        assertTrue(planner.worthChecking(ALDARIN, null, hunted, filler, 5, 8));
        assertFalse(planner.worthChecking(SARIM, null, hunted, filler, 5, 1));
        // Only one filler can be taken before reset, but several hunted tasks can be accepted together.
        assertTrue(planner.worthChecking(Port.CORSAIR_COVE, null, hunted, filler, 5, 1));
        assertFalse(planner.worthChecking(Port.CORSAIR_COVE, null, hunted, filler, 1, 1));
        // Time and reward already banked on this trip do not change the comparison.
        CourierCyclePlanner midTrip =
                new CourierCyclePlanner(optimizer(), new CourierTimeModel(100_000, 0), PlanningGoal.SOUP_FASTEST);
        assertFalse(midTrip.worthChecking(SARIM, null, hunted, filler.subList(0, 2), 5, 1));
    }

    @Test
    public void experiencePlansStillAvoidPortsWithoutBoards() throws ReflectiveOperationException {
        CourierPlan plan = plan(PlanningGoal.EXPERIENCE, ALDARIN, Map.of(ALDARIN, List.of(beer, wine)));

        assertTrue(plan.selectedOffers.isEmpty());
    }

    private CourierPlan plan(PlanningGoal goal, Port start, Map<Port, List<CourierTask>> observed)
            throws ReflectiveOperationException {
        return plan(goal, start, observed, List.of(), 8);
    }

    private CourierPlan plan(
            PlanningGoal goal,
            Port start,
            Map<Port, List<CourierTask>> observed,
            List<ActiveTask> held,
            int tasksUntilReset)
            throws ReflectiveOperationException {
        PortTaskCatalog catalog = new PortTaskCatalog();
        Field byId = PortTaskCatalog.class.getDeclaredField("byId");
        byId.setAccessible(true);
        byId.set(catalog, tasks);
        Map<Port, List<CourierTask>> offers =
                goal == PlanningGoal.EXPERIENCE ? observed : catalog.withSoupOffers(observed, 99, ignored::contains);
        return new CourierCyclePlanner(optimizer(), new CourierTimeModel(0, 0), goal)
                .plan(start, null, held, offers, 99, 5, tasksUntilReset);
    }

    private CourierTask task(int id, int level, Port board, Port pickup, Port delivery, int quantity, int experience) {
        CourierTask task = new CourierTask(
                id, id, "Task " + id, level, board, 100 + id, "Cargo " + id, quantity, experience, pickup, delivery);
        tasks.put(id, task);
        return task;
    }

    private static RouteOptimizer optimizer() {
        PortGraph graph = new PortGraph((from, to, size) -> Optional.empty());
        graph.setBoatSize(BoatSize.SKIFF);
        SailingRouteCache.load(BoatSize.SKIFF, RuneLiteAPI.GSON).applyTo(graph);
        return new RouteOptimizer(graph.detachedSnapshot(null));
    }
}
