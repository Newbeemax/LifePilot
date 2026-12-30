package app.lifepilot.ports.plan;

import app.lifepilot.domain.plan.InterpretedNote;
import java.util.Optional;

/** Only the original text crosses the local AI boundary. */
public interface TimeInterpretationGateway {
    Optional<InterpretedNote> interpret(String note);
}
