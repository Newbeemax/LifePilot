package app.lifepilot.application;

import app.lifepilot.diagnostics.Diagnostics;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.slf4j.MDC;

/** Previews run outside the transaction. Carry only the server trace across thread boundaries. */
public final class ModelJob {
    private ModelJob() {}

    public static <T> CompletableFuture<T> start(String operation, Supplier<T> work, T fallback) {
        String trace = MDC.get("traceId");
        return CompletableFuture.supplyAsync(() -> traced(trace, work))
                .orTimeout(35, TimeUnit.SECONDS)
                .exceptionally(error -> traced(trace, () -> {
                    Diagnostics.warning(
                            operation, error instanceof TimeoutException ? "MODEL_TIMEOUT" : "PREVIEW_FAILED");
                    return fallback;
                }));
    }

    private static <T> T traced(String trace, Supplier<T> work) {
        String previous = MDC.get("traceId");
        try {
            if (trace != null) MDC.put("traceId", trace);
            return work.get();
        } finally {
            if (previous == null) MDC.remove("traceId");
            else MDC.put("traceId", previous);
        }
    }
}
