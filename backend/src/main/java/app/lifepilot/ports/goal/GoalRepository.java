package app.lifepilot.ports.goal;

import app.lifepilot.domain.goal.GoalSpec.Summary;
import java.util.List;

/** Operations are scoped by the application workspace lock. */
public interface GoalRepository {
    List<Summary> list(Long before);

    String title(long id);

    long insert(String title);

    void link(long stage, long goal);

    boolean planned(long task);
}
