package app.lifepilot.domain.plan;

import static app.lifepilot.domain.plan.SchedulePreview.Status.*;

import app.lifepilot.domain.plan.SchedulePreview.*;
import app.lifepilot.domain.plan.ScheduleRequest.Candidate;
import java.time.Instant;
import java.util.*;

/** Check all proposed appointments together. A tie between new appointments has no silent winner. */
final class ConflictDetector {
    List<Overlap> withBaseline(TimeSlot appointment, DailyPlan baseline) {
        List<Overlap> result = new ArrayList<>();
        for (var entry : baseline.items()) {
            if (entry.start() == null) continue;
            var overlap = appointment.intersect(entry.start(), entry.end());
            if (overlap != null) result.add(new Overlap(Candidate.key(entry.taskId()), overlap));
        }
        return result;
    }

    List<Overlap> withCandidates(String id, TimeSlot appointment, Map<String, TimeSlot> proposals) {
        List<Overlap> result = new ArrayList<>();
        proposals.forEach((other, slot) -> {
            if (id.equals(other)) return;
            var overlap = appointment.intersect(slot.start(), slot.end());
            if (overlap != null) result.add(new Overlap(other, overlap));
        });
        return result;
    }

    Status unavailable(ScheduleEngine.Work work, FreeTime free, FreeTime allowed, Instant from, Instant until) {
        int minutes = work.time().duration().minutes();
        if (allowed.minutes() >= minutes) return FRAGMENTED;
        if (from.isAfter(work.time().earliestStart()) || until.isBefore(work.endBound())) return PREDECESSOR;
        if (free.minutes() < minutes) return OVER_CAPACITY;
        var deadline = work.time().deadline();
        if (deadline != null && !deadline.isAfter(work.time().latestFinish())) return DEADLINE;
        return WINDOW_TOO_SHORT;
    }
}
