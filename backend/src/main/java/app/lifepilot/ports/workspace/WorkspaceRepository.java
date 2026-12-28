package app.lifepilot.ports.workspace;

import app.lifepilot.domain.workspace.VerifiedAccount;
import app.lifepilot.domain.workspace.Workspace;
import java.time.LocalDate;
import java.util.Optional;

public interface WorkspaceRepository {
    Optional<Workspace> lockOwned(VerifiedAccount account);

    /** False if a competing transaction already bound this database. */
    boolean insertProfile(VerifiedAccount account, Workspace initial);

    boolean hasExistingData();

    boolean claimDay(VerifiedAccount account, LocalDate day);
}
