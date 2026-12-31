package app.lifepilot;

import static org.assertj.core.api.Assertions.assertThat;

import app.lifepilot.application.ModelJob;
import app.lifepilot.diagnostics.Diagnostics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class DiagnosticsTest {
    @Test
    void failedJobRetainsOnlyTheTraceAndReturnsFallback(CapturedOutput logs) {
        try {
            MDC.put("traceId", "trace-fixture");
            Diagnostics.action("PRIVATE_ACTION");
            assertThat(MDC.get("action")).isNull();
            Diagnostics.action("review");
            assertThat(MDC.get("action")).isEqualTo("review");
            var worker = new java.util.concurrent.atomic.AtomicReference<String>();
            var result = ModelJob.start(
                    "goal.expand",
                    () -> {
                        worker.set(MDC.get("traceId") + "|" + MDC.get("action"));
                        throw new IllegalStateException("PRIVATE_PROMPT");
                    },
                    "fallback");
            assertThat(result.join()).isEqualTo("fallback");
            assertThat(worker.get()).isEqualTo("trace-fixture|null");
            assertThat(logs.getAll())
                    .contains("PREVIEW_FAILED", "goal.expand")
                    .doesNotContain("PRIVATE_PROMPT", "PRIVATE_ACTION");
        } finally {
            MDC.remove("traceId");
            MDC.remove("action");
        }
    }
}
