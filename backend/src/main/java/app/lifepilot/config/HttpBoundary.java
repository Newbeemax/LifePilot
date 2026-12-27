package app.lifepilot.config;

import app.lifepilot.api.Failures;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
class HttpBoundary {
    @Bean
    SecurityFilterChain security(
            HttpSecurity http,
            ObjectMapper mapper,
            @Value("${lifepilot.token-sha256}") String digest,
            @Value("${springdoc.api-docs.enabled:false}") boolean docs)
            throws Exception {
        byte[] expected = HexFormat.of().parseHex(digest.trim());
        if (expected.length != 32) throw new IllegalStateException("Invalid credential configuration");
        // No browser session or cookie authentication. Credentials are explicit bearer headers.
        http.csrf(c -> c.disable())
                .requestCache(c -> c.disable())
                .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> {
                    a.requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")
                            .permitAll();
                    if (docs) a.requestMatchers("/v3/api-docs").hasRole("DESKTOP");
                    a.requestMatchers("/api/v1/**")
                            .hasRole("DESKTOP")
                            .anyRequest()
                            .denyAll();
                })
                .exceptionHandling(c -> c.authenticationEntryPoint((req, res, ex) -> {
                            res.setHeader("WWW-Authenticate", "Bearer");
                            fail(res, 401, mapper);
                        })
                        .accessDeniedHandler((req, res, ex) -> fail(res, 403, mapper)))
                .addFilterBefore(
                        new OncePerRequestFilter() {
                            @Override
                            protected void doFilterInternal(
                                    HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                                    throws ServletException, IOException {
                                String trace = UUID.randomUUID().toString();
                                long start = System.nanoTime();
                                MDC.put("traceId", trace);
                                response.setHeader("X-Trace-Id", trace);
                                try {
                                    String auth = request.getHeader("Authorization");
                                    if (auth != null
                                            && auth.startsWith("Bearer ")
                                            && valid(auth.substring(7), expected)) {
                                        var context = SecurityContextHolder.createEmptyContext();
                                        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                                                "local-desktop",
                                                null,
                                                List.of(new SimpleGrantedAuthority("ROLE_DESKTOP"))));
                                        SecurityContextHolder.setContext(context);
                                    }
                                    chain.doFilter(request, response);
                                } finally {
                                    try {
                                        var route =
                                                request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                                        var logger = LoggerFactory.getLogger("lifepilot.access");
                                        if (response.getStatus() >= 400
                                                || !request.getRequestURI().startsWith("/actuator/health")) {
                                            if (MDC.get("code") == null)
                                                MDC.put("code", response.getStatus() >= 400 ? "HTTP_ERROR" : "OK");
                                            logger.atInfo()
                                                    .addKeyValue(
                                                            "route", route == null ? "unmatched" : route.toString())
                                                    .addKeyValue("status", response.getStatus())
                                                    .addKeyValue(
                                                            "durationMs",
                                                            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
                                                    .log("http");
                                        }
                                    } finally {
                                        MDC.remove("traceId");
                                        MDC.remove("code");
                                    }
                                }
                            }
                        },
                        AnonymousAuthenticationFilter.class);
        return http.build();
    }

    private static boolean valid(String value, byte[] expected) {
        try {
            return MessageDigest.isEqual(
                    expected, MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void fail(HttpServletResponse res, int status, ObjectMapper mapper) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        mapper.writeValue(res.getOutputStream(), Failures.problem(status, List.of()));
    }
}
