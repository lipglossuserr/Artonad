package com.artonad.backend.notification;

import com.artonad.backend.security.JwtService;
import com.artonad.backend.security.SecurityConfig;
import com.artonad.backend.timeline.TimelineController;
import com.artonad.backend.timeline.TimelineService;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = {
        NotificationController.class,
        TimelineController.class
    },
    properties = {
        "app.jwt.secret=artonad-isolated-test-secret-not-for-production"
    }
)
@Import({
    SecurityConfig.class,
    JwtService.class
})
class NotificationApiSecurityTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtService jwtService;

    @MockitoBean
    NotificationService notificationService;

    @MockitoBean
    TimelineService timelineService;

    private String bearer(long id, String role) {

        return "Bearer "
            + jwtService.generateToken(id, role);
    }

    @Test
    void rejectsUnauthenticatedRequests() throws Exception {

        mvc.perform(get("/api/v1/notifications/me"))
            .andExpect(status().isUnauthorized());

        mvc.perform(patch("/api/v1/notifications/91/read")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"read\":true}"))
            .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/incidents/101/timeline"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidJwt() throws Exception {

        mvc.perform(get("/api/v1/notifications/me")
                .header("Authorization", "Bearer invalid-token"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void allFourRolesCanReadTheirInbox() throws Exception {

        when(notificationService.getMyNotifications(21L))
            .thenReturn(List.of());

        for (String role : List.of(
                "TOURIST",
                "RESPONDER",
                "ADMIN",
                "COORDINATOR")) {

            mvc.perform(get("/api/v1/notifications/me")
                    .header("Authorization", bearer(21L, role)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        }

        verify(notificationService, times(4))
            .getMyNotifications(21L);
    }

    @Test
    void userIdComesFromJwt() throws Exception {

        when(notificationService.getMyNotifications(21L))
            .thenReturn(List.of());

        mvc.perform(get("/api/v1/notifications/me")
                .param("userId", "99")
                .header("Authorization",
                        bearer(21L, "RESPONDER")))
            .andExpect(status().isOk());

        verify(notificationService)
            .getMyNotifications(21L);

        verify(notificationService, never())
            .getMyNotifications(99L);
    }

    @Test
    void marksOwnedNotificationAsRead() throws Exception {

        when(notificationService.markAsRead(91L, 21L))
            .thenReturn(new NotificationResponse(
                91L,
                "ASSIGNMENT_CREATED",
                101L,
                501L,
                "New assignment",
                true,
                Instant.parse("2026-11-24T09:00:00Z")
            ));

        mvc.perform(patch("/api/v1/notifications/91/read")
                .header("Authorization",
                        bearer(21L, "RESPONDER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"read\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(91))
            .andExpect(jsonPath("$.read").value(true));
    }

    @Test
    void rejectsUnownedNotification() throws Exception {

        when(notificationService.markAsRead(91L, 99L))
            .thenThrow(new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Notification not found"
            ));

        mvc.perform(patch("/api/v1/notifications/91/read")
                .header("Authorization",
                        bearer(99L, "TOURIST"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"read\":true}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidReadRequests() throws Exception {

        for (String body : List.of(
                "{\"read\":false}",
                "{\"read\":null}",
                "{}")) {

            mvc.perform(patch("/api/v1/notifications/91/read")
                    .header("Authorization",
                            bearer(21L, "RESPONDER"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(notificationService);
    }

    @Test
    void staffCanReadTimeline() throws Exception {

        when(timelineService.getTimeline(101L))
            .thenReturn(List.of());

        for (String role : List.of(
                "ADMIN", "COORDINATOR")) {

            mvc.perform(get("/api/v1/incidents/101/timeline")
                    .header("Authorization",
                            bearer(21L, role)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        }
    }

    @Test
    void nonStaffCannotReadTimeline() throws Exception {

        for (String role : List.of(
                "TOURIST", "RESPONDER")) {

            mvc.perform(get("/api/v1/incidents/101/timeline")
                    .header("Authorization",
                            bearer(21L, role)))
                .andExpect(status().isForbidden());
        }

        verifyNoInteractions(timelineService);
    }

    @Test
    void legacyIncidentEndpointRemainsRemoved() throws Exception {

        mvc.perform(get("/incidents")
                .header("Authorization",
                        bearer(21L, "TOURIST")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error")
                    .value("NOT_FOUND"));
    }

    @Test
    void unsupportedIncidentMethodReturns405() throws Exception {

        mvc.perform(patch("/api/v1/incidents")
                .header("Authorization",
                        bearer(21L, "ADMIN")))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(jsonPath("$.error")
                    .value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unlistedEndpointsRemainDenied() throws Exception {

        mvc.perform(get("/api/v1/unknown")
                .header("Authorization",
                        bearer(21L, "ADMIN")))
            .andExpect(status().isForbidden());
    }


    @Test
    void invalidNumericIdsReturnBadRequest()
            throws Exception {

        mvc.perform(patch("/api/v1/notifications/abc/read")
                .header("Authorization", bearer(21L, "RESPONDER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"read\":true}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));

        mvc.perform(get("/api/v1/incidents/abc/timeline")
                .header("Authorization", bearer(2L, "ADMIN")))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(notificationService, timelineService);
    }

}