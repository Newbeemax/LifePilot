package app.lifepilot.ports.task;

import java.util.List;

/** A read-only text transformation. No workspace or execution capabilities. */
public interface DraftModel {
    List<String> propose(String text, String mode);
}
