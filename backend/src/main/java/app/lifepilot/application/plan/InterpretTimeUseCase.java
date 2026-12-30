package app.lifepilot.application.plan;

import app.lifepilot.domain.plan.*;
import app.lifepilot.ports.plan.TimeInterpretationGateway;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Read-only local inference. The caller captures the clock before starting the request. */
@Service
@Profile("desktop")
public class InterpretTimeUseCase {
    private final TimeInterpretationGateway gateway;

    public InterpretTimeUseCase(TimeInterpretationGateway gateway) {
        this.gateway = gateway;
    }

    public Optional<TimeNormalizer.Preview> preview(
            String note, PlanningContext context, LocalDate selected, DayParts periods) {
        if (note == null || note.isBlank() || note.length() > 1000) return Optional.empty();
        var normalizer = new TimeNormalizer(context, selected, periods);
        return gateway.interpret(note).map(batch -> normalizer.normalize(note, batch));
    }
}
