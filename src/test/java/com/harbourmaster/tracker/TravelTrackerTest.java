package com.harbourmaster.tracker;

import static com.harbourmaster.Fixtures.*;
import static org.junit.Assert.*;

import com.harbourmaster.ApiStub;
import com.harbourmaster.HarbourmasterConfig;
import com.harbourmaster.data.BoatSize;
import com.harbourmaster.data.PortGraph;
import com.harbourmaster.model.*;
import com.harbourmaster.optimizer.RouteOptimizer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.gameval.DBTableID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarbitID;
import org.junit.Test;

public class TravelTrackerTest {
    private final TravelTracker tracker = new TravelTracker();
    private boolean teleportsEnabled;
    private boolean recoveryEnabled;
    private final HarbourmasterConfig config = new HarbourmasterConfig() {
        @Override
        public boolean shipwrightRecovery() {
            return recoveryEnabled;
        }

        @Override
        public boolean sailorsAmuletPandemonium() {
            return recoveryEnabled;
        }

        @Override
        public boolean moonclanTeleport() {
            return recoveryEnabled;
        }

        @Override
        public boolean aldarinTeleport() {
            return teleportsEnabled;
        }

        @Override
        public boolean sailorsAmuletDeepfinPoint() {
            return teleportsEnabled;
        }

        @Override
        public boolean summonBoat() {
            return teleportsEnabled;
        }

        @Override
        public boolean teleportToBoat() {
            return teleportsEnabled;
        }
    };
    private final Map<Integer, Integer> varbits = new HashMap<>();
    private final Map<Integer, Item[]> containers = new HashMap<>();
    private final Client client = ApiStub.of(Client.class, (method, arguments) -> {
        switch (method) {
            case "getVarbitValue":
                return varbits.getOrDefault(arguments[0], 0);
            case "getLocalPlayer":
                return null;
            case "getDBTableField":
                return new Object[] {
                    Port.fromDatabaseRow((Integer) arguments[0]).ordinal()
                };
            case "getItemContainer":
                Item[] items = containers.get(arguments[0]);
                return items == null
                        ? null
                        : ApiStub.of(ItemContainer.class, (operation, ignored) -> {
                            assertEquals("getItems", operation);
                            return items;
                        });
            default:
                throw new AssertionError(method);
        }
    });

    @Test
    public void damageProtectionFollowsTheCourierBoatWhileAnotherBoatWasLastBoarded() {
        varbits.put(VarbitID.SAILING_LAST_PERSONAL_BOAT_BOARDED, 2);
        varbits.put(VarbitID.SAILING_BOAT_1_KEEL, 5);
        Client boats = ApiStub.of(Client.class, (method, arguments) -> {
            if (method.equals("getVarbitValue")) {
                return varbits.getOrDefault(arguments[0], 0);
            }
            assertEquals("getDBTableField", method);
            if (arguments[1].equals(DBTableID.SailingBoatKeel.COL_FACILITY_STATS)) {
                return new Object[] {
                    arguments[0].equals(DBTableID.SailingBoatKeel.Row.SAILING_BOAT_RUNE_KEEL_2X5)
                            ? DBTableID.SailingBoatFacilityStats.Row.SAILING_BOAT_RUNE_KEEL_2X5_STATS
                            : DBTableID.SailingBoatFacilityStats.Row.SAILING_BOAT_BRONZE_KEEL_2X5_STATS
                };
            }
            return new Object[] {
                arguments[0].equals(DBTableID.SailingBoatFacilityStats.Row.SAILING_BOAT_RUNE_KEEL_2X5_STATS) ? 800 : 100
            };
        });
        TravelContext courier = new TravelContext(1, A, BoatSize.SLOOP, false, false, List.of(), null);

        assertEquals(8, tracker.damageReduction(boats, courier, courier.boatSize));
        assertEquals(1, tracker.damageReduction(boats, null, BoatSize.SLOOP));
        assertEquals(0, tracker.damageReduction(boats, null, BoatSize.RAFT));
    }

    @Test
    public void manualSelectionsAllowTeleportsWithoutGearSuppliesOrUnlocks() {
        varbits.put(VarbitID.SAILING_LAST_PERSONAL_BOAT_BOARDED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_OWNED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_PORT, A.ordinal());
        varbits.put(VarbitID.SAILING_BOAT_1_TELEPORT_FOCUS, 1);
        varbits.put(VarbitID.SPELLBOOK, 2);
        List<ActiveTask> tasks = List.of(accepted(courier(1, Port.ALDARIN, A, 1000)));

        teleportsEnabled = true;
        assertTrue(usesSummon(plan(A, tasks)));

        teleportsEnabled = false;
        containers.put(InventoryID.INV, new Item[] {
            new Item(ItemID.NZONE_TELETAB_ALDARIN, 10), new Item(ItemID.POH_TABLET_TELEPORTBOATTOME, 10)
        });
        assertFalse(usesSummon(plan(A, tasks)));
    }

    @Test
    public void enabledAmuletAllowsSummoningWithoutOpeningTheHold() {
        varbits.put(VarbitID.SAILING_LAST_PERSONAL_BOAT_BOARDED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_OWNED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_PORT, A.ordinal());
        varbits.put(VarbitID.SAILING_BOAT_1_TELEPORT_FOCUS, 1);
        teleportsEnabled = true;
        List<ActiveTask> tasks = List.of(accepted(courier(1, Port.DEEPFIN_POINT, A, 1000)));

        assertTrue(usesSummon(plan(A, tasks)));
    }

    @Test
    public void summoningAndReturningRespectTheCourierBoatsOwnFocus() {
        teleportsEnabled = true;
        varbits.put(VarbitID.SAILING_LAST_PERSONAL_BOAT_BOARDED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_OWNED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_PORT, A.ordinal());
        varbits.put(VarbitID.SAILING_BOAT_2_OWNED, 1);
        varbits.put(VarbitID.SAILING_BOAT_2_PORT, B.ordinal());
        varbits.put(VarbitID.SAILING_BOAT_2_TELEPORT_FOCUS, 2);
        List<ActiveTask> pickup = List.of(accepted(courier(1, Port.ALDARIN, A, 1000)));

        varbits.put(VarbitID.SAILING_BOAT_1_TELEPORT_FOCUS, 0);
        assertFalse(usesSummon(plan(A, pickup)));
        varbits.put(VarbitID.SAILING_BOAT_1_TELEPORT_FOCUS, 1);
        assertTrue(usesSummon(plan(A, pickup)));

        List<ActiveTask> delivery = List.of(loaded(courier(1, A, C, 1000)));
        assertFalse(plan(B, delivery).available);
        varbits.put(VarbitID.SAILING_BOAT_1_TELEPORT_FOCUS, 2);
        RoutePlan returning = plan(B, delivery);
        assertTrue(returning.available);
        assertEquals(TravelStep.Kind.TELEPORT, returning.legs.get(0).steps.get(0).kind);
        assertEquals(
                A.navigationLocation, returning.legs.get(0).steps.get(0).points.get(0));
    }

    @Test
    public void parkedBoatWithGreaterFocusEnablesTeleportWithoutBoardingIt() {
        teleportsEnabled = true;
        varbits.put(VarbitID.SAILING_LAST_PERSONAL_BOAT_BOARDED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_OWNED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_PORT, A.ordinal());
        varbits.put(VarbitID.SAILING_BOAT_1_TELEPORT_FOCUS, 1);
        varbits.put(VarbitID.SAILING_BOAT_5_OWNED, 1);
        varbits.put(VarbitID.SAILING_BOAT_5_PORT, D.ordinal());
        varbits.put(VarbitID.SAILING_BOAT_5_TELEPORT_FOCUS, 2);

        RoutePlan route = plan(A, List.of(accepted(courier(1, D, A, 1000))));

        assertTrue(route.available);
        assertEquals(TravelStep.Kind.TELEPORT, route.legs.get(0).steps.get(0).kind);
        assertEquals(D.navigationLocation, route.legs.get(0).steps.get(0).points.get(0));
        assertEquals(TravelStep.Kind.SUMMON, route.legs.get(0).steps.get(1).kind);
    }

    @Test
    public void recoveryRequiresAShipwrightAndNoCourierCargo() {
        varbits.put(VarbitID.SAILING_LAST_PERSONAL_BOAT_BOARDED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_OWNED, 1);
        varbits.put(VarbitID.SAILING_BOAT_1_PORT, Port.ALDARIN.ordinal());
        recoveryEnabled = true;
        CourierTask task = courier(1, Port.PANDEMONIUM, A, 1000);

        RouteLeg arrival = plan(Port.ALDARIN, List.of(accepted(task))).legs.get(0);
        assertEquals(TravelStep.Kind.TELEPORT, arrival.steps.get(0).kind);
        TravelStep recovery = arrival.steps.get(arrival.steps.size() - 1);
        assertEquals(TravelStep.Kind.RECOVER, recovery.kind);
        assertEquals(Port.PANDEMONIUM, recovery.destination);

        RoutePlan partial = plan(Port.ALDARIN, List.of(new ActiveTask(1, task.id, task, 1, 0)));
        assertTrue(partial.available);
        assertTrue(partial.legs.get(0).sailingOnly());

        RoutePlan noShipwright = plan(Port.ALDARIN, List.of(accepted(courier(2, Port.LUNAR_ISLE, A, 1000))));
        assertTrue(noShipwright.available);
        assertTrue(noShipwright.legs.get(0).sailingOnly());
    }

    private RoutePlan plan(Port start, List<ActiveTask> tasks) {
        PortGraph graph = new PortGraph(
                        (from, to, size) -> Optional.of(new RouteLeg(null, null, 1000, List.of(from, to))))
                .detachedSnapshot(null);
        return new RouteOptimizer(graph, tracker.read(client, tasks, config, null)).optimize(start, tasks);
    }

    @Test
    public void remindsOnlyWhenTheBoatCanSafelyBeSummoned() {
        TravelContext away = travel(Port.PORT_SARIM, false);
        assertTrue(remind(PlanningGoal.SOUP_FASTEST, Port.ALDARIN, away, false));
        assertTrue(remind(PlanningGoal.SOUP_FASTEST, Port.SUNSET_COAST, away, false));

        assertFalse(remind(PlanningGoal.SOUP_EASY, Port.ALDARIN, away, false));
        assertFalse(remind(PlanningGoal.SOUP_FASTEST, Port.PORT_SARIM, away, false));
        assertFalse(remind(PlanningGoal.SOUP_FASTEST, null, away, false));
        assertFalse(remind(PlanningGoal.SOUP_FASTEST, Port.ALDARIN, travel(Port.ALDARIN, false), false));
        assertFalse(remind(PlanningGoal.SOUP_FASTEST, Port.ALDARIN, travel(null, false), false));
        assertFalse(remind(PlanningGoal.SOUP_FASTEST, Port.ALDARIN, travel(Port.PORT_SARIM, true), false));
        assertFalse(remind(PlanningGoal.SOUP_FASTEST, Port.ALDARIN, away, true));
        TravelContext cannotSummon = new TravelContext(1, Port.PORT_SARIM, null, false, false, List.of(), null);
        assertFalse(remind(PlanningGoal.SOUP_FASTEST, Port.ALDARIN, cannotSummon, false));
    }

    private static boolean usesSummon(RoutePlan plan) {
        assertTrue(plan.available);
        return plan.legs.stream()
                .flatMap(leg -> leg.steps.stream())
                .anyMatch(step -> step.kind == TravelStep.Kind.SUMMON);
    }

    private static boolean remind(PlanningGoal mode, Port dock, TravelContext travel, boolean loaded) {
        return TravelTracker.boatReminder(mode, dock, travel, loaded) != null;
    }

    private static TravelContext travel(Port boatPort, boolean aboard) {
        TravelMethod summon = new TravelMethod(null, boatPort, 1, TravelStep.Kind.SUMMON, "Summon", 5, null);
        return new TravelContext(1, boatPort, null, aboard, false, List.of(), summon);
    }
}
