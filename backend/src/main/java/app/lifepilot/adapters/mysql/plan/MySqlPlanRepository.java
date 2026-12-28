package app.lifepilot.adapters.mysql.plan;

import app.lifepilot.domain.plan.DailyPlan;
import app.lifepilot.ports.plan.PlanRepository;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Repository;

/** A confirmation appends a snapshot. Historical items are never overwritten. */
@Repository
class MySqlPlanRepository implements PlanRepository {
    private final PlanMapper mapper;

    MySqlPlanRepository(PlanMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public DailyPlan current(LocalDate day) {
        Long rev = mapper.revision(day);
        if (rev == null) return new DailyPlan(day, 0, List.of());
        return new DailyPlan(
                day,
                rev,
                mapper.items(day).stream()
                        .map(row -> new DailyPlan.Entry(
                                row.taskId(), instant(row.startAt()), instant(row.endAt()), row.estimated()))
                        .toList());
    }

    @Override
    public Set<Long> schedulable(Set<Long> ids) {
        return ids.isEmpty() ? Set.of() : mapper.schedulable(ids);
    }

    @Override
    public void append(DailyPlan next) {
        if (next.revision() > 1) requireOne(mapper.retire(next.day(), next.revision() - 1));
        requireOne(mapper.insert(next.day(), next.revision()));
        long id = mapper.planId(next.day());
        int pos = 0;
        for (var item : next.items()) {
            requireOne(mapper.add(
                    id,
                    ++pos,
                    new PlanMapper.StoredItem(item.taskId(), utc(item.start()), utc(item.end()), item.estimated())));
        }
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static LocalDateTime utc(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static void requireOne(int count) {
        if (count != 1) throw new IllegalStateException("Plan write count");
    }
}
