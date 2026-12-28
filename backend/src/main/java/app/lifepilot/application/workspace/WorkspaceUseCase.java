package app.lifepilot.application.workspace;

import app.lifepilot.domain.workspace.VerifiedAccount;
import app.lifepilot.domain.workspace.Workspace;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceUseCase {
    private final WorkspaceRepository repository;
    private final Clock clock;

    public WorkspaceUseCase(WorkspaceRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    // An absent row must not take a gap lock. The singleton primary key arbitrates first opens.
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Workspace open(VerifiedAccount account, ZoneId initialZone) {
        var existing = repository.lockOwned(account);
        if (existing.isPresent()) return existing.get();
        if (account.verification() == VerifiedAccount.Verification.OFFLINE) throw new AccessDenied();

        var initial = new Workspace(initialZone, true, true);
        if (repository.insertProfile(account, initial)) {
            // A restored or damaged database may contain private data without its owner row.
            if (repository.hasExistingData()) throw new AccessDenied();
            return initial;
        }
        return repository.lockOwned(account).orElseThrow(AccessDenied::new);
    }

    /** Reserve only at display time. Opening a workspace never consumes the daily prompt. */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public boolean claimDailyPrompt(VerifiedAccount account) {
        var workspace = repository.lockOwned(account).orElseThrow(AccessDenied::new);
        return workspace.dailyPromptEnabled()
                && repository.claimDay(account, LocalDate.now(clock.withZone(workspace.zone())));
    }

    public static final class AccessDenied extends RuntimeException {
        public AccessDenied() {
            super("Workspace access denied");
        }
    }
}
