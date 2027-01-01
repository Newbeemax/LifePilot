package app.lifepilot.ports.goal;

import app.lifepilot.domain.goal.GoalSpec.*;
import java.util.Optional;

/** Only the submitted note and the selected suggestion go to the optional companion. */
public interface GoalGateway {
    Optional<Advice> suggest(String note);

    Optional<Route> expand(String note, Choice choice);
}
