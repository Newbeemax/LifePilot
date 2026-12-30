package app.lifepilot.application.plan;

import static org.assertj.core.api.Assertions.*;

import app.lifepilot.domain.plan.*;
import app.lifepilot.domain.plan.TimeConstraint.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class InterpretTimeUseCaseTest {
    private static final PlanningContext CLOCK =
            new PlanningContext(Instant.parse("2026-12-29T21:00:00Z"), ZoneId.of("Australia/Melbourne"));

    record Sample(String note, InterpretedNote result, List<String> expected) {}

    @Test
    void replaySyntheticBilingualNotesFromLocalQwenWithoutNetwork() throws IOException {
        var mapper = JsonMapper.builder().build();
        try (var input = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(getClass().getResourceAsStream("/plan/interpret.jsonl")),
                StandardCharsets.UTF_8))) {
            var lines = input.lines().toList();
            assertThat(lines).hasSize(10);
            for (String line : lines) {
                var sample = mapper.readValue(line, Sample.class);
                var service = new InterpretTimeUseCase(text -> {
                    assertThat(text).isEqualTo(sample.note());
                    return Optional.of(sample.result());
                });
                var preview = service.preview(sample.note(), CLOCK, CLOCK.today(), DayParts.defaults())
                        .orElseThrow();
                assertThat(preview.unassignedText()).isFalse();
                assertThat(preview.items())
                        .extracting(item -> item.resolution() instanceof NeedsReview review
                                ? review.reason().name()
                                : "READY")
                        .as(sample.note())
                        .containsExactlyElementsOf(sample.expected());
                if (sample.note().contains("project report") || sample.note().contains("完成项目报告")) {
                    var ready = (Ready) preview.items().getFirst().resolution();
                    assertThat(ready.day()).isEqualTo(LocalDate.of(2026, 12, 31));
                    assertThat(ready.deadline()).isEqualTo(Instant.parse("2026-12-31T06:00:00Z"));
                    assertThat(ready.fixed()).isFalse();
                    assertThat(ready.duration()).isEqualTo(DurationEstimate.choose(120, null));
                }
            }
        }
    }

    @Test
    void offlineModelAndInvalidRequestsHaveNoPreview() {
        var service = new InterpretTimeUseCase(note -> {
            assertThat(note).isEqualTo("no model");
            return Optional.empty();
        });
        for (String note : List.of(" ", "📖".repeat(501), "no model")) {
            assertThat(service.preview(note, CLOCK, CLOCK.today(), DayParts.defaults()))
                    .isEmpty();
        }
    }
}
