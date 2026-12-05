package com.artonad.backend.auth;

import com.artonad.backend.security.JwtService;
import com.artonad.backend.security.SecurityConfig;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.ArgumentCaptor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = {
        AuthController.class,
        AdminUserController.class
    },
    properties = {
        "app.jwt.secret=artonad-isolated-auth-test-secret-not-for-production"
    }
)
@Import({
    SecurityConfig.class,
    JwtService.class
})
class AuthApiRegressionTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtService jwtService;

    @Autowired
    PasswordEncoder passwordEncoder;

    @MockitoBean
    AppUserRepository repository;

    private static final String SIGNUP_BODY = """
        {
            "name": "Test Citizen",
            "email": "citizen@example.com",
            "username": "testcitizen",
            "password": "TestPassword123",
            "role": "ADMIN"
        }
        """;

    private String adminBody(String role) {

        return """
            {
                "name": "Test Professional",
                "email": "professional@example.com",
                "username": "professional",
                "password": "TestPassword123",
                "role": "%s"
            }
            """.formatted(role);
    }

    private String bearer(long userId, String role) {

        return "Bearer "
            + jwtService.generateToken(userId, role);
    }

    @Test
    void publicSignupAlwaysCreatesTourist() throws Exception {

        mvc.perform(post("/api/v1/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SIGNUP_BODY))
            .andExpect(status().isCreated())
            .andExpect(content().string(
                "User registered successfully"
            ));

        var captor =
            ArgumentCaptor.forClass(AppUser.class);

        verify(repository).save(captor.capture());

        AppUser saved = captor.getValue();

        assertEquals("TOURIST", saved.getRole());

        assertNotEquals(
            "TestPassword123",
            saved.getPasswordHash()
        );

        assertTrue(passwordEncoder.matches(
            "TestPassword123",
            saved.getPasswordHash()
        ));
    }

    @Test
    void signupRejectsDuplicateUsername() throws Exception {

        when(repository.existsByUsername("testcitizen"))
            .thenReturn(true);

        mvc.perform(post("/api/v1/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SIGNUP_BODY))
            .andExpect(status().isConflict());

        verify(repository, never()).save(any(AppUser.class));
    }

    @Test
    void signupRejectsDuplicateEmail() throws Exception {

        when(repository.existsByEmail("citizen@example.com"))
            .thenReturn(true);

        mvc.perform(post("/api/v1/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SIGNUP_BODY))
            .andExpect(status().isConflict());

        verify(repository, never()).save(any(AppUser.class));
    }

    @Test
    void signupRejectsInvalidInput() throws Exception {

        mvc.perform(post("/api/v1/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                        "name": "",
                        "email": "invalid",
                        "username": "",
                        "password": "123"
                    }
                    """))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "TOURIST",
        "ADMIN",
        "RESPONDER",
        "COORDINATOR"
    })
    void loginReturnsCorrectRoleAndJwt(String role)
            throws Exception {

        AppUser user = mock(AppUser.class);

        when(user.getUserId()).thenReturn(21L);
        when(user.getName()).thenReturn("Test User");
        when(user.getRole()).thenReturn(role);

        when(user.getPasswordHash()).thenReturn(
            passwordEncoder.encode("TestPassword123")
        );

        when(repository.findByUsername("testuser"))
            .thenReturn(Optional.of(user));

        String response = mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {
                            "username": "testuser",
                            "password": "TestPassword123"
                        }
                        """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value(role))
            .andExpect(jsonPath("$.userId").value(21))
            .andExpect(jsonPath("$.name").value("Test User"))
            .andExpect(jsonPath("$.token").isString())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String token = com.jayway.jsonpath.JsonPath.read(
            response, "$.token"
        );

        var claims = jwtService.validateToken(token);

        assertEquals("21", claims.getSubject());
        assertEquals(role, claims.get("role", String.class));
    }

    @Test
    void loginRejectsUnknownUsername() throws Exception {

        when(repository.findByUsername("unknown"))
            .thenReturn(Optional.empty());

        mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                        "username": "unknown",
                        "password": "TestPassword123"
                    }
                    """))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void loginRejectsWrongPassword() throws Exception {

        AppUser user = mock(AppUser.class);

        when(user.getPasswordHash()).thenReturn(
            passwordEncoder.encode("CorrectPassword123")
        );

        when(repository.findByUsername("testuser"))
            .thenReturn(Optional.of(user));

        mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                        "username": "testuser",
                        "password": "WrongPassword123"
                    }
                    """))
            .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "RESPONDER",
        "COORDINATOR"
    })
    void adminCreatesProfessionalAccount(String role)
            throws Exception {

        AppUser saved = mock(AppUser.class);

        when(saved.getUserId()).thenReturn(31L);
        when(saved.getName()).thenReturn("Test Professional");
        when(saved.getRole()).thenReturn(role);

        when(repository.saveAndFlush(any(AppUser.class)))
            .thenReturn(saved);

        mvc.perform(post("/api/v1/admin/users")
                .header("Authorization", bearer(2L, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(adminBody(role)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.userId").value(31))
            .andExpect(jsonPath("$.role").value(role));

        var captor =
            ArgumentCaptor.forClass(AppUser.class);

        verify(repository).saveAndFlush(captor.capture());

        AppUser account = captor.getValue();

        assertEquals(role, account.getRole());

        assertTrue(passwordEncoder.matches(
            "TestPassword123",
            account.getPasswordHash()
        ));
    }

    @Test
    void nonAdminCannotCreateProfessionalAccounts()
            throws Exception {

        for (String role : List.of(
                "TOURIST",
                "RESPONDER",
                "COORDINATOR")) {

            mvc.perform(post("/api/v1/admin/users")
                    .header("Authorization", bearer(21L, role))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(adminBody("RESPONDER")))
                .andExpect(status().isForbidden());
        }

        verifyNoInteractions(repository);
    }

    @Test
    void unauthenticatedUserCannotCreateProfessionalAccount()
            throws Exception {

        mvc.perform(post("/api/v1/admin/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content(adminBody("RESPONDER")))
            .andExpect(status().isUnauthorized());

        verifyNoInteractions(repository);
    }

    @Test
    void adminCannotCreateAdditionalAdminThroughThisEndpoint()
            throws Exception {

        mvc.perform(post("/api/v1/admin/users")
                .header("Authorization", bearer(2L, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(adminBody("ADMIN")))
            .andExpect(status().isBadRequest());

        verify(repository, never())
            .saveAndFlush(any(AppUser.class));
    }

    @Test
    void adminCreationRejectsDuplicateUsername()
            throws Exception {

        when(repository.existsByUsername("professional"))
            .thenReturn(true);

        mvc.perform(post("/api/v1/admin/users")
                .header("Authorization", bearer(2L, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(adminBody("RESPONDER")))
            .andExpect(status().isConflict());

        verify(repository, never())
            .saveAndFlush(any(AppUser.class));
    }

    @Test
    void signupRejectsOversizedFields() throws Exception {

        for (String body : List.of(
                SIGNUP_BODY.replace(
                    "Test Citizen", "A".repeat(101)),
                SIGNUP_BODY.replace(
                    "testcitizen", "a".repeat(101)),
                SIGNUP_BODY.replace(
                    "TestPassword123", "a".repeat(73)))) {

            mvc.perform(post("/api/v1/auth/signup")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(repository);
    }

    @Test
    void signupRejectsPasswordExceedingBcryptByteLimit()
            throws Exception {

        mvc.perform(post("/api/v1/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SIGNUP_BODY.replace(
                    "TestPassword123", "\u00e9".repeat(40))))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(repository);
    }

    @Test
    void signupHandlesDatabaseUniquenessConflict()
            throws Exception {

        when(repository.save(any(AppUser.class)))
            .thenThrow(
                new org.springframework.dao.DataIntegrityViolationException(
                    "Test uniqueness conflict"
                )
            );

        mvc.perform(post("/api/v1/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(SIGNUP_BODY))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error").value("CONFLICT"));
    }

    @Test
    void adminCreationRejectsDuplicateEmail()
            throws Exception {

        when(repository.existsByEmail("professional@example.com"))
            .thenReturn(true);

        mvc.perform(post("/api/v1/admin/users")
                .header("Authorization", bearer(2L, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(adminBody("RESPONDER")))
            .andExpect(status().isConflict());

        verify(repository, never())
            .saveAndFlush(any(AppUser.class));
    }

}