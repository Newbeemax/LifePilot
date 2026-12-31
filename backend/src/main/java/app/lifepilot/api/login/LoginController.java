package app.lifepilot.api.login;

import app.lifepilot.api.SessionAccess;
import app.lifepilot.application.login.LoginUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LoginController {
    private final LoginUseCase login;

    public LoginController(LoginUseCase login) {
        this.login = login;
    }

    public record LoginRequest(@NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 128) String password) {
        @Override
        public String toString() {
            return "LoginRequest[redacted]";
        }
    }

    public record LoginResponse(String username, String zone) {}

    @PostMapping(value = "/api/v1/sessions", consumes = "application/json", produces = "application/json")
    public LoginResponse create(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        var previous = http.getSession(false);
        if (previous != null) previous.invalidate();
        var result = login.login(request.username(), request.password());
        var session = http.getSession(true);
        session.setAttribute(SessionAccess.ACCOUNT, result.account());
        return new LoginResponse(result.username(), result.zone());
    }
}
