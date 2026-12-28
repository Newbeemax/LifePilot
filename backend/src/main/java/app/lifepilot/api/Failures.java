package app.lifepilot.api;

import java.net.URI;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;

public final class Failures {
    private Failures() {}

    public record Violation(String field, String code) {}

    public static ProblemDetail problem(int status, List<Violation> violations) {
        String code =
                switch (status) {
                    case 400 -> "MALFORMED";
                    case 401 -> "UNAUTHENTICATED";
                    case 403 -> "FORBIDDEN";
                    case 404 -> "NOT_FOUND";
                    case 405 -> "METHOD_NOT_ALLOWED";
                    case 406 -> "NOT_ACCEPTABLE";
                    case 409 -> "CONFLICT";
                    case 415 -> "UNSUPPORTED_MEDIA_TYPE";
                    case 422 -> "INVALID_INPUT";
                    case 503 -> "UNAVAILABLE";
                    default -> status >= 500 ? "INTERNAL" : "REQUEST_REJECTED";
                };
        MDC.put("code", code);
        var body = ProblemDetail.forStatusAndDetail(
                org.springframework.http.HttpStatusCode.valueOf(status),
                "Request failed. Refer to the error code and trace ID.");
        body.setType(URI.create("urn:lifepilot:error:" + code));
        body.setInstance(URI.create("urn:uuid:" + MDC.get("traceId")));
        body.setProperty("code", code);
        body.setProperty("traceId", MDC.get("traceId"));
        if (!violations.isEmpty()) body.setProperty("violations", violations);
        return body;
    }
}
