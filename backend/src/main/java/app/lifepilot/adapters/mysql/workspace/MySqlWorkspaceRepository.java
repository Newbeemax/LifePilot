package app.lifepilot.adapters.mysql.workspace;

import app.lifepilot.domain.workspace.VerifiedAccount;
import app.lifepilot.domain.workspace.Workspace;
import app.lifepilot.ports.workspace.WorkspaceRepository;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
class MySqlWorkspaceRepository implements WorkspaceRepository {
    private final WorkspaceMapper mapper;

    MySqlWorkspaceRepository(WorkspaceMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Workspace> lockOwned(VerifiedAccount account) {
        return Optional.ofNullable(mapper.lockOwned(subject(account)))
                .map(row ->
                        new Workspace(ZoneId.of(row.zoneName()), row.sensingPaused(), "L1".equals(row.initiative())));
    }

    @Override
    public boolean insertProfile(VerifiedAccount account, Workspace initial) {
        try {
            if (mapper.insertProfile(subject(account), initial.zone().getId()) != 1) {
                throw new IllegalStateException("Workspace creation failed");
            }
            return true;
        } catch (DuplicateKeyException alreadyBound) {
            return false;
        }
    }

    @Override
    public boolean hasExistingData() {
        return mapper.hasExistingData();
    }

    @Override
    public boolean claimDay(VerifiedAccount account, LocalDate day) {
        return mapper.claimDay(subject(account), day) == 1;
    }

    private static byte[] subject(VerifiedAccount account) {
        return account.subject().getBytes(StandardCharsets.UTF_8);
    }
}
