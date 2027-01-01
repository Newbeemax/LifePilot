package app.lifepilot.diagnostics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Only application-defined labels. No throwable messages, model data or request values. */
public final class Diagnostics {
    private static final Logger LOG = LoggerFactory.getLogger("lifepilot.fault");

    private Diagnostics() {}

    // The same interface serves multiple actions. Unknown values never enter the log.
    private static final java.util.Set<String> ACTIONS = java.util.Set.of(
            """
            generate poll confirm start manual catalog choose review save schedule arrange day cancel replan
            view pause revoke exclude include clear tick tick_zh get link unlink watch off correct dismiss
            tray_en tray_zh mute unmute enable disable reject later smaller edit export restore"""
                    .split("\\s+"));

    public static void action(String name) {
        if (name != null && ACTIONS.contains(name)) org.slf4j.MDC.put("action", name);
    }

    public static void warning(String operation, String code) {
        LOG.atWarn()
                .addKeyValue("operation", operation)
                .addKeyValue("code", code)
                .log("recovered");
    }

    public static void error(String operation, String code) {
        LOG.atError()
                .addKeyValue("operation", operation)
                .addKeyValue("code", code)
                .log("failed");
    }
}
