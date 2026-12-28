package app.lifepilot.application.login;

import app.lifepilot.application.workspace.WorkspaceUseCase;
import app.lifepilot.domain.workspace.VerifiedAccount;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class LoginUseCase {
    private final WorkspaceUseCase workspaces;
    private final String username;
    private final String verifier;
    private final ZoneId zone;
    private final Pbkdf2PasswordEncoder passwords = new Pbkdf2PasswordEncoder(
            "", 16, 600000, Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);

    public LoginUseCase(WorkspaceUseCase workspaces, @Value("${lifepilot.local-login:}") String configuration) {
        this.workspaces = workspaces;
        String[] fields = configuration.strip().split("[|]", -1);
        if (fields.length != 3 || !fields[0].matches("[a-zA-Z0-9_.-]{1,64}") || !fields[2].matches("[0-9a-fA-F]{96}")) {
            username = null;
            verifier = null;
            zone = null;
            return;
        }
        username = fields[0];
        zone = ZoneId.of(fields[1]);
        verifier = fields[2];
    }

    public record Result(String username, String zone, VerifiedAccount account) {}

    public Result login(String name, String password) {
        if (verifier == null || !passwords.matches(password, verifier) || !username.equals(name)) {
            throw new InvalidCredentials();
        }
        // The local verifier owns this identity. Never take the subject or zone from the client.
        var account = new VerifiedAccount("local:" + username, VerifiedAccount.Verification.LOCAL);
        var workspace = workspaces.open(account, zone);
        return new Result(username, workspace.zone().getId(), account);
    }

    public static final class InvalidCredentials extends RuntimeException {}
}
