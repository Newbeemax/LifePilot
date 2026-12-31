package app.lifepilot.api;

import static app.lifepilot.api.Failures.problem;

import app.lifepilot.application.plan.PlanUseCase;
import app.lifepilot.application.task.TaskUseCase;
import java.util.List;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalid(MethodArgumentNotValidException ex) {
        return problem(
                422,
                ex.getBindingResult().getFieldErrors().stream()
                        .map(e -> new Failures.Violation(e.getField().replaceAll("\\[[^]]*\\]", "[]"), e.getCode()))
                        .toList());
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ProblemDetail methodInvalid(HandlerMethodValidationException ex) {
        if (ex.isForReturnValue()) return problem(500, List.of());
        return problem(
                422,
                ex.getParameterValidationResults().stream()
                        .map(r -> new Failures.Violation(r.getMethodParameter().getParameterName(), "INVALID"))
                        .toList());
    }

    @ExceptionHandler({
        app.lifepilot.application.login.LoginUseCase.InvalidCredentials.class,
        TaskUseCase.SignInRequired.class
    })
    ProblemDetail invalidCredentials() {
        return problem(401, List.of());
    }

    @ExceptionHandler(app.lifepilot.application.workspace.WorkspaceUseCase.AccessDenied.class)
    ProblemDetail wrongOwner() {
        return problem(403, List.of());
    }

    @ExceptionHandler(TaskUseCase.MissingTask.class)
    ProblemDetail taskNotFound() {
        return problem(404, List.of());
    }

    @ExceptionHandler(PlanUseCase.InvalidPlan.class)
    ProblemDetail invalidPlan() {
        return problem(422, List.of());
    }

    @ExceptionHandler({DuplicateKeyException.class, TaskUseCase.Conflict.class, PlanUseCase.StalePlan.class})
    ProblemDetail conflict() {
        return problem(409, List.of());
    }

    @ExceptionHandler({
        DataAccessResourceFailureException.class,
        TransientDataAccessException.class,
        CannotCreateTransactionException.class
    })
    ProblemDetail unavailable(Exception ex) {
        org.slf4j.MDC.put("failure", ex.getClass().getSimpleName());
        return problem(503, List.of());
    }

    @ExceptionHandler({
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.beans.TypeMismatchException.class
    })
    ProblemDetail malformed() {
        return problem(400, List.of());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception ex) {
        org.slf4j.MDC.put("failure", ex.getClass().getSimpleName());
        return problem(ex instanceof ErrorResponse err ? err.getStatusCode().value() : 500, List.of());
    }
}
