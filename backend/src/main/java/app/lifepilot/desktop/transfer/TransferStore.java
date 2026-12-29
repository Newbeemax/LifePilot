package app.lifepilot.desktop.transfer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;

/** Reuse the profile lock taken by task and plan writes. No locks survive user interaction. */
final class TransferStore {
    private final DataSource database;

    TransferStore(DataSource database) {
        this.database = database;
    }

    private interface Work<T> {
        T run(Connection c) throws Exception;
    }

    private <T> T transaction(Work<T> work) throws Exception {
        try (var c = database.getConnection()) {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (Exception ex) {
                c.rollback();
                throw ex;
            }
        }
    }

    static final class WrongWorkspace extends IOException {}

    record Current(UUID origin, String zone, String level, byte[] rows) {}

    private Current current(Connection c, String owner) throws Exception {
        try (var s = c.prepareStatement(
                """
            SELECT preferences->>'$.transferId',zone_name,preferences->>'$.initiative'
            FROM local_profile WHERE id=1 AND subject_id=? FOR UPDATE
            """)) {
            s.setBytes(1, owner.getBytes(StandardCharsets.UTF_8));
            try (var r = s.executeQuery()) {
                if (!r.next()) throw new WrongWorkspace();
                var id = r.getString(1);
                return new Current(
                        id == null ? null : UUID.fromString(id),
                        r.getString(2),
                        r.getString(3),
                        PortableData.snapshot(c));
            }
        }
    }

    PortableData capture(String owner) throws Exception {
        return transaction(c -> {
            Current state = current(c, owner);
            UUID id = state.origin();
            if (id == null) {
                id = UUID.randomUUID();
                try (var s = c.prepareStatement(
                        "UPDATE local_profile SET preferences=JSON_SET(preferences,'$.transferId',?) WHERE id=1")) {
                    s.setString(1, id.toString());
                    s.executeUpdate();
                }
            }
            return new PortableData(owner, id, Instant.now(), state.zone(), state.level(), state.rows());
        });
    }

    private Current verify(Connection c, PortableData data) throws Exception {
        var state = current(c, data.subject());
        if (state.origin() != null && !state.origin().equals(data.origin())) throw new WrongWorkspace();
        // A newly created local login can claim a backup only before it has accumulated work.
        try (var s = c.createStatement()) {
            if (state.origin() == null) {
                try (var r = s.executeQuery(
                        "SELECT EXISTS(SELECT 1 FROM task) OR EXISTS(SELECT 1 FROM daily_plan) OR EXISTS(SELECT 1 FROM goal) OR EXISTS(SELECT 1 FROM recurrence_rule) OR EXISTS(SELECT 1 FROM intervention)")) {
                    r.next();
                    if (r.getBoolean(1)) throw new WrongWorkspace();
                }
            }
            // Device history is outside V001 transfer scope. Never detach it from a session silently.
            try (var r = s.executeQuery(
                    "SELECT EXISTS(SELECT 1 FROM activity_event) OR EXISTS(SELECT 1 FROM task_app) OR EXISTS(SELECT 1 FROM daily_activity)")) {
                r.next();
                if (r.getBoolean(1)) throw new WrongWorkspace();
            }
        }
        return state;
    }

    Current before(PortableData data) throws Exception {
        return transaction(c -> verify(c, data));
    }

    void replace(PortableData data, Current expected) throws Exception {
        transaction(c -> {
            var state = verify(c, data);
            if (!Objects.equals(state.origin(), expected.origin())
                    || !state.zone().equals(expected.zone())
                    || !Objects.equals(state.level(), expected.level())
                    || !Arrays.equals(state.rows(), expected.rows())) throw new WrongWorkspace();
            PortableData.clear(c);
            data.load(c);
            try (var s = c.prepareStatement(
                    """
                UPDATE local_profile SET zone_name=?,preferences=JSON_SET(JSON_REMOVE(preferences,'$.checkIns'),'$.initiative',?,'$.transferId',?),
                sensing_paused=TRUE,last_prompt_day=NULL WHERE id=1
                """)) {
                s.setString(1, data.zone());
                s.setString(2, data.initiative());
                s.setString(3, data.origin().toString());
                s.executeUpdate();
            }
            try (var s = c.createStatement()) {
                s.executeUpdate("DELETE FROM consent");
            }
            return null;
        });
    }
}
