package app.lifepilot.domain.workspace;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Internal result of account verification. Never bind this value from an HTTP or IPC request.
 * The desktop bearer token alone cannot establish an account.
 */
public record VerifiedAccount(String subject, Verification verification) {
    public enum Verification {
        ONLINE,
        LOCAL,
        OFFLINE
    }

    public VerifiedAccount {
        Objects.requireNonNull(verification);
        if (subject == null
                || subject.isBlank()
                || subject.length() > 128
                || !StandardCharsets.UTF_8.newEncoder().canEncode(subject)
                || subject.getBytes(StandardCharsets.UTF_8).length > 128) {
            throw new IllegalArgumentException("Invalid account identifier");
        }
    }

    @Override
    public String toString() {
        return "VerifiedAccount[" + verification + "]";
    }
}
