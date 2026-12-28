package app.lifepilot.ports.plan;

import app.lifepilot.domain.plan.DailyPlan;
import java.time.LocalDate;
import java.util.Set;

/** Reads and appends snapshots inside an already authorised workspace transaction. */
public interface PlanRepository {
    DailyPlan current(LocalDate day);

    Set<Long> schedulable(Set<Long> ids);

    void append(DailyPlan next);
}
