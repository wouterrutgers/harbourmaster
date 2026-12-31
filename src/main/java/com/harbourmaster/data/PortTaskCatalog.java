package com.harbourmaster.data;

import com.harbourmaster.model.CourierTask;
import com.harbourmaster.model.PlanningGoal;
import com.harbourmaster.model.Port;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.Quest;
import net.runelite.api.gameval.DBTableID;

@Singleton
public final class PortTaskCatalog {
    private static final Set<Integer> SPECIAL_TASK_ROWS = Set.of(
            DBTableID.PortTask.Row.PORT_TASK_SAILING_INTRO,
            DBTableID.PortTask.Row.PORT_TASK_PRYING_TIMES,
            DBTableID.PortTask.Row.PORT_TASK_BLANK,
            DBTableID.PortTask.Row.PORT_TASK_LOCKED);
    private static final Map<Integer, List<Quest>> GUARANTEED_OFFER_QUESTS = Map.of(
            DBTableID.PortTask.Row.PORT_TASK_ALDARIN_COURIER_11,
                    List.of(Quest.CHILDREN_OF_THE_SUN, Quest.SONG_OF_THE_ELVES),
            DBTableID.PortTask.Row.PORT_TASK_PRIFDDINAS_COURIER_15,
                    List.of(Quest.SONG_OF_THE_ELVES, Quest.LUNAR_DIPLOMACY),
            DBTableID.PortTask.Row.PORT_TASK_PORT_ROBERTS_COURIER_11, List.of(Quest.LUNAR_DIPLOMACY),
            DBTableID.PortTask.Row.PORT_TASK_PORT_TYRAS_COURIER_16, List.of(Quest.REGICIDE, Quest.LUNAR_DIPLOMACY));
    private final TaskRewards rewards = new TaskRewards();
    private Map<Integer, CourierTask> byId = Map.of();
    private Map<Integer, CourierTask> byRow = Map.of();
    private Set<Integer> ignoredTaskIds = Set.of();
    private Set<Integer> ignoredRows = Set.of();
    private boolean loaded;

    public void load(Client client) {
        Map<Integer, CourierTask> identifiers = new HashMap<>();
        Map<Integer, CourierTask> rows = new HashMap<>();
        Set<Integer> ignoredIdentifiers = new HashSet<>();
        Set<Integer> ignoredDatabaseRows = new HashSet<>(SPECIAL_TASK_ROWS);
        for (int row : client.getDBTableRows(DBTableID.PortTask.ID)) {
            if (SPECIAL_TASK_ROWS.contains(row)) {
                continue;
            }
            if (integer(client, row, DBTableID.PortTask.COL_TASK_TYPE, 0) != 0) {
                ignoredIdentifiers.add(integer(client, row, DBTableID.PortTask.COL_TASK_ID, 0));
                ignoredDatabaseRows.add(row);
                continue;
            }
            CourierTask task = readRow(client, row);
            identifiers.put(task.id, task);
            rows.put(row, task);
        }
        byId = Map.copyOf(identifiers);
        byRow = Map.copyOf(rows);
        ignoredTaskIds = Set.copyOf(ignoredIdentifiers);
        ignoredRows = Set.copyOf(ignoredDatabaseRows);
        loaded = true;
    }

    private CourierTask readRow(Client client, int row) {
        int item = integer(client, row, DBTableID.PortTask.COL_CARGO, 0);
        return new CourierTask(
                integer(client, row, DBTableID.PortTask.COL_TASK_ID, 0),
                row,
                (String) field(client, row, DBTableID.PortTask.COL_NAME, 0),
                integer(client, row, DBTableID.PortTask.COL_LEVEL_REQUIRED, 0),
                port(client, row, DBTableID.PortTask.COL_STARTING_PORT),
                item,
                client.getItemDefinition(item).getName(),
                integer(client, row, DBTableID.PortTask.COL_CARGO, 1),
                rewards.forRow(row),
                port(client, row, DBTableID.PortTask.COL_CARGO_PORT),
                port(client, row, DBTableID.PortTask.COL_ENDING_PORT));
    }

    private static Port port(Client client, int row, int column) {
        return Objects.requireNonNull(
                Port.fromDatabaseRow(integer(client, row, column, 0)), "Unknown port in task row " + row);
    }

    private static Object field(Client client, int row, int column, int tuple) {
        return client.getDBTableField(row, column, tuple)[0];
    }

    private static int integer(Client client, int row, int column, int tuple) {
        return (Integer) field(client, row, column, tuple);
    }

    public CourierTask byId(int id) {
        return byId.get(id);
    }

    public CourierTask byRow(int row) {
        return byRow.get(row);
    }

    public Map<Port, List<CourierTask>> withGuaranteedOffers(
            Map<Port, List<CourierTask>> observed, int sailingLevel, Predicate<Quest> completed) {
        Map<Port, List<CourierTask>> offers = new EnumMap<>(Port.class);
        offers.putAll(observed);
        GUARANTEED_OFFER_QUESTS.forEach((row, quests) -> {
            CourierTask task = byRow(row);
            if (task != null
                    && task.level <= sailingLevel
                    && !observed.containsKey(task.board)
                    && quests.stream().allMatch(completed)) {
                offers.put(task.board, List.of(task));
            }
        });
        return Map.copyOf(offers);
    }

    /** Assumes Port Sarim and Pandemonium tasks are on those boards until they are read, so plans lead there. */
    public Map<Port, List<CourierTask>> withSoupOffers(
            Map<Port, List<CourierTask>> observed, int sailingLevel, Predicate<CourierTask> ignored) {
        Map<Port, List<CourierTask>> offers = new EnumMap<>(Port.class);
        byId.values().stream()
                // Round trips between the two are not always listed.
                .filter(task -> PlanningGoal.isSarimPandemonium(task)
                        && task.pickup == task.board
                        && task.level <= sailingLevel
                        && !ignored.test(task))
                .sorted(Comparator.comparingInt(task -> task.id))
                .forEach(task -> offers.computeIfAbsent(task.board, board -> new ArrayList<>())
                        .add(task));
        offers.putAll(observed);
        return Map.copyOf(offers);
    }

    /** A likely lap from the hunted board: up to three of its tasks, as they are not all offered every time. */
    public List<CourierTask> huntedLap(PlanningGoal goal, int sailingLevel, Predicate<CourierTask> ignored) {
        return byId.values().stream()
                .filter(task -> task.board == goal.board()
                        && goal.accepts(task)
                        && task.level <= sailingLevel
                        && !ignored.test(task))
                .sorted(Comparator.<CourierTask>comparingInt(task -> -task.level)
                        .thenComparingInt(task -> task.id))
                .limit(3)
                .collect(Collectors.toList());
    }

    public List<CourierTask> fillerLap(int sailingLevel, Predicate<CourierTask> ignored) {
        return withSoupOffers(Map.of(), sailingLevel, ignored).values().stream()
                .flatMap(tasks -> tasks.stream().limit(2))
                .sorted(Comparator.comparingInt(task -> task.id))
                .collect(Collectors.toList());
    }

    public boolean isIgnoredTask(int id) {
        return ignoredTaskIds.contains(id);
    }

    public boolean isIgnoredRow(int row) {
        return ignoredRows.contains(row);
    }

    public boolean isLoaded() {
        return loaded;
    }
}
