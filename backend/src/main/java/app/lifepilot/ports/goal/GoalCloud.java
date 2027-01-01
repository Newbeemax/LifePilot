package app.lifepilot.ports.goal;

import java.util.List;

/** Only goal previews can create a cloud request. Never expose OAuth credentials. */
public interface GoalCloud {
    record Model(String slug, String label) {}

    record Connection(String status, boolean connected, List<Model> models, String issue, long tokens) {}

    interface Preview extends GoalGateway {
        void cancel();

        String issue();
    }

    String preference(String value);

    Connection manage(String action);

    Preview bind(String model);
}
