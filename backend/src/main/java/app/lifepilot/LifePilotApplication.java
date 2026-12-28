package app.lifepilot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class LifePilotApplication {
    public static void main(String[] args) {
        if (args.length == 1 && ("--managed-desktop".equals(args[0]) || "--installed-desktop".equals(args[0]))) {
            try {
                app.lifepilot.desktop.DesktopRuntime.run(
                        LifePilotApplication.class, "--installed-desktop".equals(args[0]));
            } catch (Exception failed) {
                System.err.println("DESKTOP_START_FAILED");
                System.exit(1);
            }
            return;
        }
        SpringApplication.run(LifePilotApplication.class, args);
    }
}
