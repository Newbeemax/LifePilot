package app.lifepilot.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class WorkspaceTime {
    @Bean
    Clock workspaceClock() {
        return Clock.systemUTC();
    }
}
