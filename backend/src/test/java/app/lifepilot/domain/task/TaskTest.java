package app.lifepilot.domain.task;

import static app.lifepilot.domain.task.Task.State.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TaskTest {
    @Test
    void checksEveryPairOfStatesIncludingRetries() {
        var permitted = Map.of(
                PENDING, EnumSet.of(ACTIVE, PARTIAL, COMPLETED, CANCELLED),
                ACTIVE, EnumSet.of(PAUSED, PARTIAL, COMPLETED, CANCELLED),
                PAUSED, EnumSet.of(ACTIVE, PARTIAL, COMPLETED, CANCELLED),
                PARTIAL, EnumSet.of(ACTIVE, COMPLETED, CANCELLED),
                COMPLETED, EnumSet.of(PENDING),
                CANCELLED, EnumSet.of(PENDING));
        for (var from : Task.State.values()) {
            var task = new Task(1L, new Task.Fields("draft", null, null), from);
            for (var to : Task.State.values()) {
                assertThat(task.transitionTo(to, null).isPresent())
                        .as("%s -> %s", from, to)
                        .isEqualTo(permitted.get(from).contains(to));
            }
        }
    }

    @Test
    void attachesNotesOnlyToResultsAndPreservesTheOriginalSnapshot() {
        var task = new Task(1L, new Task.Fields("draft", null, null), ACTIVE);
        assertThat(task.transitionTo(PAUSED, "note")).isEmpty();
        var change = task.transitionTo(COMPLETED, "  submitted  ").orElseThrow();
        assertThat(change.before().state()).isEqualTo(ACTIVE);
        assertThat(change.after().state()).isEqualTo(COMPLETED);
        assertThat(change.note()).isEqualTo("submitted");
        assertThat(change.endsSession()).isTrue();
        assertThat(change.withdrawsReminders()).isTrue();
        assertThat(change.after().editable()).isFalse();
    }
}
