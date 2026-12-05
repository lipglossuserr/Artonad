package com.artonad.backend.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = Sprint2RouteSecurityTest.Probe.class,
    properties = "app.jwt.secret=artonad-route-security-test-secret-only"
)
@Import({
    SecurityConfig.class,
    JwtService.class,
    JwtAuthenticationFilter.class,
    Sprint2RouteSecurityTest.Probe.class
})
class Sprint2RouteSecurityTest {

    private static final String SECRET =
        "artonad-route-security-test-secret-only";

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtService jwtService;

    // Test-only controller.
    // A 204 response proves that the security filter
    // allowed the request to reach the controller.

    @RestController
    public static class Probe {

        @RequestMapping("/api/v1/**")
        public ResponseEntity<Void> probe() {
            return ResponseEntity.noContent().build();
        }
    }

    static Stream<Arguments> routes() {

        String staff = "ADMIN,COORDINATOR";
        String all = "ADMIN,COORDINATOR,RESPONDER,TOURIST";
        String staffResponder = "ADMIN,COORDINATOR,RESPONDER";

        return Stream.of(

            Arguments.of("POST", "/admin/users", "ADMIN"),
            Arguments.of("POST", "/responders", "ADMIN"),

            Arguments.of("POST", "/incidents", "TOURIST"),
            Arguments.of("GET", "/incidents", staff),
            Arguments.of("GET", "/incidents/101", all),
            Arguments.of("GET", "/responders", staff),
            Arguments.of("GET", "/zones", staff),

            Arguments.of("GET", "/responders/me", "RESPONDER"),
            Arguments.of("GET", "/responders/7", staffResponder),

            Arguments.of("PATCH",
                "/responders/me/availability", "RESPONDER"),
            Arguments.of("PATCH",
                "/responders/me/location", "RESPONDER"),

            Arguments.of("GET",
                "/incidents/101/recommendations", staff),
            Arguments.of("GET",
                "/incidents/101/assignments", staff),
            Arguments.of("POST",
                "/incidents/101/assignments", staff),

            Arguments.of("GET", "/assignments/me", "RESPONDER"),
            Arguments.of("GET", "/assignments/501", staffResponder),

            Arguments.of("POST",
                "/assignments/501/decision", "RESPONDER"),
            Arguments.of("PATCH",
                "/assignments/501/status", "RESPONDER"),

            Arguments.of("POST", "/assignments/501/cancel", staff),
            Arguments.of("POST", "/assignments/501/reassign", staff),

            Arguments.of("GET",
                "/incidents/101/timeline", staff),

            Arguments.of("GET", "/notifications/me", all),
            Arguments.of("PATCH", "/notifications/91/read", all),

            Arguments.of("POST", "/resources", all),
            Arguments.of("GET", "/resources/me", all),
            Arguments.of("GET", "/resources", staff),
            Arguments.of("PATCH", "/resources/301/availability", all),
            Arguments.of("PATCH", "/resources/301/verification", "ADMIN"),

            Arguments.of("GET", "/analytics/summary", staff),
            Arguments.of("GET", "/analytics/responder-workload", staff)
        );
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("routes")
    void verifiesEveryRole(
            String method, String path, String allowedRoles)
            throws Exception {

        var httpMethod = HttpMethod.valueOf(method);
        var allowed = List.of(allowedRoles.split(","));

        // Unauthenticated access must always fail.

        mvc.perform(request(httpMethod, "/api/v1" + path))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        // Test all four authentication roles.

        for (String role : List.of(
                "ADMIN", "COORDINATOR", "RESPONDER", "TOURIST")) {

            var response = mvc.perform(
                request(httpMethod, "/api/v1" + path)
                    .header("Authorization", "Bearer "
                        + jwtService.generateToken(21L, role))
            );

            if (allowed.contains(role)) {
                response.andExpect(status().isNoContent());
            } else {
                response.andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("FORBIDDEN"));
            }
        }
    }

    private String signedToken(
            String subject, String role,
            Instant expiration, String secret) {

        var builder = Jwts.builder()
            .subject(subject)
            .claim("role", role);

        if (expiration != null) {
            builder.expiration(Date.from(expiration));
        }

        return builder.signWith(
            Keys.hmacShaKeyFor(
                secret.getBytes(StandardCharsets.UTF_8)
            )
        ).compact();
    }

    private void rejectsToken(String token) throws Exception {

        mvc.perform(get("/api/v1/notifications/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredJwtIsRejected() throws Exception {

        rejectsToken(signedToken(
            "21", "RESPONDER",
            Instant.now().minusSeconds(60), SECRET
        ));
    }

    @Test
    void incorrectlySignedJwtIsRejected() throws Exception {

        rejectsToken(signedToken(
            "21", "ADMIN",
            Instant.now().plusSeconds(600),
            "another-isolated-signing-key-for-tests-only"
        ));
    }

    @Test
    void invalidIdentityClaimsAreRejected() throws Exception {

        var expiry = Instant.now().plusSeconds(600);

        rejectsToken(signedToken("21", "UNKNOWN", expiry, SECRET));
        rejectsToken(signedToken("0", "ADMIN", expiry, SECRET));
        rejectsToken(signedToken("abc", "ADMIN", expiry, SECRET));
        rejectsToken(signedToken("21", "ADMIN", null, SECRET));
    }

    @Test
    void localReactCorsPreflightWorks() throws Exception {

        mvc.perform(options("/api/v1/incidents")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers",
                        "Authorization,Content-Type"))
            .andExpect(status().isOk())
            .andExpect(header().string(
                "Access-Control-Allow-Origin",
                "http://localhost:5173"
            ));

        mvc.perform(options("/api/v1/incidents")
                .header("Origin", "https://unapproved.example")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden());
    }

    @Test
    void unknownPathsAndMethodsRemainDenied() throws Exception {

        String token = "Bearer "
            + jwtService.generateToken(2L, "ADMIN");

        mvc.perform(get("/api/v1/unknown")
                .header("Authorization", token))
            .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/analytics/summary")
                .header("Authorization", token))
            .andExpect(status().isForbidden());
    }
}