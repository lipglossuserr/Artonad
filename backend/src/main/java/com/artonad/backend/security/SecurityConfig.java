package com.artonad.backend.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import jakarta.servlet.DispatcherType;
import java.util.List;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtFilter) throws Exception {

        http
            .cors(cors -> cors.configurationSource(
                    corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session ->
                session.sessionCreationPolicy(
                    SessionCreationPolicy.STATELESS))

            .authorizeHttpRequests(auth -> auth

                .dispatcherTypeMatchers(
                    DispatcherType.ERROR).permitAll()

                // Public authentication endpoints
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/auth/login",
                    "/api/v1/auth/signup"
                ).permitAll()

                .requestMatchers(
                    "/actuator/health"
                ).permitAll()

                // Admin-only operations
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/admin/users",
                    "/api/v1/responders"
                ).hasRole("ADMIN")

                // SOS reporting
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/incidents"
                ).hasRole("TOURIST")

                // Staff monitoring
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/incidents",
                    "/api/v1/responders",
                    "/api/v1/zones"
                ).hasAnyRole("ADMIN", "COORDINATOR")

                // Incident detail
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/incidents/*"
                ).hasAnyRole(
                    "ADMIN",
                    "COORDINATOR",
                    "TOURIST",
                    "RESPONDER"
                )

                // Responder's own profile
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/responders/me"
                ).hasRole("RESPONDER")

                .requestMatchers(HttpMethod.PATCH,
                    "/api/v1/responders/me/availability",
                    "/api/v1/responders/me/location"
                ).hasRole("RESPONDER")

                // Responder profile detail
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/responders/*"
                ).hasAnyRole(
                    "ADMIN",
                    "COORDINATOR",
                    "RESPONDER"
                )

                // Recommendations, assignments and timeline
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/incidents/*/recommendations",
                    "/api/v1/incidents/*/assignments",
                    "/api/v1/incidents/*/timeline"
                ).hasAnyRole("ADMIN", "COORDINATOR")

                // Assignment creation, cancellation and reassignment
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/incidents/*/assignments",
                    "/api/v1/assignments/*/cancel",
                    "/api/v1/assignments/*/reassign"
                ).hasAnyRole("ADMIN", "COORDINATOR")

                // Responder's own assignments
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/assignments/me"
                ).hasRole("RESPONDER")

                // Assignment detail
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/assignments/*"
                ).hasAnyRole(
                    "ADMIN",
                    "COORDINATOR",
                    "RESPONDER"
                )

                // Assignment acceptance or rejection
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/assignments/*/decision"
                ).hasRole("RESPONDER")

                // Assignment progress
                .requestMatchers(HttpMethod.PATCH,
                    "/api/v1/assignments/*/status"
                ).hasRole("RESPONDER")

                // Notifications
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/notifications/me"
                ).authenticated()

                .requestMatchers(HttpMethod.PATCH,
                    "/api/v1/notifications/*/read"
                ).authenticated()

                // Optional push notification devices
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/devices"
                ).authenticated()

                .requestMatchers(HttpMethod.DELETE,
                    "/api/v1/devices/*"
                ).authenticated()

                // Resource registration
                .requestMatchers(HttpMethod.POST,
                    "/api/v1/resources"
                ).authenticated()

                // User's own resources
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/resources/me"
                ).authenticated()

                // Staff resource monitoring
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/resources"
                ).hasAnyRole("ADMIN", "COORDINATOR")

                // Resource availability
                .requestMatchers(HttpMethod.PATCH,
                    "/api/v1/resources/*/availability"
                ).authenticated()

                // Resource verification
                .requestMatchers(HttpMethod.PATCH,
                    "/api/v1/resources/*/verification"
                ).hasRole("ADMIN")

                // Analytics
                .requestMatchers(HttpMethod.GET,
                    "/api/v1/analytics/summary",
                    "/api/v1/analytics/responder-workload"
                ).hasAnyRole("ADMIN", "COORDINATOR")

                // Reject endpoints without explicit permission
                .anyRequest().denyAll()
            )

            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(
                    authenticationEntryPoint())
                .accessDeniedHandler(
                    accessDeniedHandler())
            )

            .addFilterBefore(
                jwtFilter,
                UsernamePasswordAuthenticationFilter.class
            );

        return http.build();
    }

    // BCrypt password hashing
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // HTTP 401: Authentication required
    @Bean
    public AuthenticationEntryPoint authenticationEntryPoint() {

        return (request, response, exception) -> {

            response.setStatus(401);

            response.setContentType(
                MediaType.APPLICATION_JSON_VALUE);

            response.getWriter().write(
                "{\"error\":\"UNAUTHORIZED\","
                + "\"message\":\"Authentication is required\"}"
            );
        };
    }

    // HTTP 403: Insufficient permissions
   @Bean
public AccessDeniedHandler accessDeniedHandler() {

    return (request, response, exception) -> {

        String path = request.getRequestURI()
                .substring(request.getContextPath().length());

        String method = request.getMethod();

        response.setContentType(
                MediaType.APPLICATION_JSON_VALUE
        );

        // Sprint 1: removed legacy endpoint
        if (path.equals("/incidents")) {

            response.setStatus(404);

            response.getWriter().write(
                """
                {"error":"NOT_FOUND","message":"The requested endpoint does not exist"}
                """
            );

            return;
        }

        // Sprint 1: unsupported incident collection method
        if (path.equals("/api/v1/incidents")
                && method.equals("PATCH")) {

            response.setStatus(405);
            response.setHeader("Allow", "GET, POST");

            response.getWriter().write(
                """
                {"error":"METHOD_NOT_ALLOWED","message":"HTTP method is not supported for this endpoint"}
                """
            );

            return;
        }

        // Sprint 2: default access denial
        response.setStatus(403);

        response.getWriter().write(
            """
            {"error":"FORBIDDEN","message":"Access denied"}
            """
        );
    };
}

    // CORS configuration
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {

        CorsConfiguration config = new CorsConfiguration();

        config.setAllowedOrigins(List.of(
            "http://localhost:5173",
            "http://127.0.0.1:5173"
        ));

        config.setAllowedMethods(List.of(
            "GET",
            "POST",
            "PUT",
            "PATCH",
            "DELETE",
            "OPTIONS"
        ));

        config.setAllowedHeaders(List.of(
            "Authorization",
            "Content-Type"
        ));

        config.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source =
            new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/api/**", config);

        return source;
    }
}