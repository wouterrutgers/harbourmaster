package com.harbourmaster.tracker;

import com.harbourmaster.model.ActiveTask;
import com.harbourmaster.model.CourierTask;
import com.harbourmaster.model.Port;
import java.util.ArrayList;
import java.util.List;

public final class CompletionTracker {
    private List<ActiveTask> previousTasks;
    private int previousCompleted;

    public List<CourierTask> observe(Port dock, List<ActiveTask> held, int completed) {
        List<CourierTask> finished = new ArrayList<>();
        if (previousTasks != null) {
            // The daily counter restarts at zero.
            int completions = completed >= previousCompleted ? completed - previousCompleted : completed;
            for (ActiveTask previous : previousTasks) {
                if (previous.definition == null || held.stream().anyMatch(task -> task.taskId == previous.taskId)) {
                    continue;
                }
                // A delivered task can wait in its slot until its rewards are claimed. Other tasks
                // that disappear without a completion were cancelled.
                if (previous.isFinished()) {
                    finished.add(previous.definition);
                } else if (completions > 0 && dock == previous.definition.delivery) {
                    completions--;
                    finished.add(previous.definition);
                }
            }
        }
        previousTasks = held;
        previousCompleted = completed;
        return finished;
    }

    public void pause() {
        previousTasks = null;
    }
}
