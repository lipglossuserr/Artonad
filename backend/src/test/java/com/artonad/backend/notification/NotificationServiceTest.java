package com.artonad.backend.notification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationServiceTest {

    private NotificationRepository repository;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        repository = mock(NotificationRepository.class);
        service = new NotificationService(repository);
    }

    @Test
    void returnsOwnNotifications() {

        NotificationResponse notification =
                new NotificationResponse(
                    91L,
                    "ASSIGNMENT_CREATED",
                    101L,
                    501L,
                    "New assignment",
                    false,
                    Instant.parse("2026-11-24T09:00:00Z")
                );

        when(repository.findByRecipient(21L))
                .thenReturn(List.of(notification));

        List<NotificationResponse> result =
                service.getMyNotifications(21L);

        assertEquals(1, result.size());
        assertEquals(91L, result.get(0).id());

        verify(repository).findByRecipient(21L);
    }

    @Test
    void returnsEmptyListWhenNoNotifications() {

        when(repository.findByRecipient(21L))
                .thenReturn(List.of());

        assertTrue(
                service.getMyNotifications(21L).isEmpty()
        );
    }

    @Test
    void marksOwnedNotificationAsRead() {

        NotificationResponse notification =
                new NotificationResponse(
                    91L,
                    "ASSIGNMENT_CREATED",
                    101L,
                    501L,
                    "New assignment",
                    true,
                    Instant.parse("2026-11-24T09:00:00Z")
                );

        when(repository.markRead(91L, 21L))
                .thenReturn(1);

        when(repository.findOwned(91L, 21L))
                .thenReturn(Optional.of(notification));

        NotificationResponse result =
                service.markAsRead(91L, 21L);

        assertTrue(result.read());

        verify(repository).markRead(91L, 21L);
    }

    @Test
    void rejectsUnownedOrMissingNotification() {

        when(repository.markRead(91L, 99L))
                .thenReturn(0);

        ResponseStatusException exception =
                assertThrows(
                    ResponseStatusException.class,
                    () -> service.markAsRead(91L, 99L)
                );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        verify(repository, never())
                .findOwned(91L, 99L);
    }
}