package com.artonad.backend.notification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DomainEventConsumerTest {

    private DomainEventRepository repository;
    private DomainEventConsumer consumer;

    @BeforeEach
    void setUp() {
        repository = mock(DomainEventRepository.class);
        consumer = new DomainEventConsumer(repository);
    }

    @Test
    void returnsFalseWhenNoEventsExist() {

        when(repository.lockNextEvent())
                .thenReturn(Optional.empty());

        assertFalse(consumer.processNextEvent());

        verify(repository, never())
                .markProcessed(anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "ASSIGNMENT_CREATED",
        "ASSIGNMENT_CANCELLED"
    })
    void notifiesAssignedResponder(String type) {

        DomainEvent event =
                new DomainEvent(1L, type, 101L, 501L, "{\"assigneeUserId\":21}");

        when(repository.lockNextEvent())
                .thenReturn(Optional.of(event));


        assertTrue(consumer.processNextEvent());

        verify(repository).createNotification(
                eq(event), eq(21L), anyString());

        verify(repository).markProcessed(1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "ASSIGNMENT_ACCEPTED",
        "ASSIGNMENT_DECLINED",
        "ASSIGNMENT_PROGRESS_UPDATED",
        "ACK_OVERDUE"
    })
    void notifiesStaff(String type) {

        DomainEvent event =
                new DomainEvent(2L, type, 101L, 501L, "{}");

        when(repository.lockNextEvent())
                .thenReturn(Optional.of(event));

        when(repository.findStaffRecipients())
                .thenReturn(List.of(2L, 22L));

        assertTrue(consumer.processNextEvent());

        verify(repository).createNotification(
                eq(event), eq(2L), anyString());

        verify(repository).createNotification(
                eq(event), eq(22L), anyString());

        verify(repository).markProcessed(2L);
    }

    @Test
    void notifiesReporterWhenResolved() {

        DomainEvent event = new DomainEvent(
                3L, "INCIDENT_RESOLVED", 101L, 501L, "{\"reporterUserId\":7}");

        when(repository.lockNextEvent())
                .thenReturn(Optional.of(event));


        assertTrue(consumer.processNextEvent());

        verify(repository).createNotification(
                eq(event), eq(7L), anyString());

        verify(repository).markProcessed(3L);
    }

    @Test
    void missingResponderDoesNotMarkEventProcessed() {

        DomainEvent event = new DomainEvent(
                4L, "ASSIGNMENT_CREATED", 101L, 501L, "{}");

        when(repository.lockNextEvent())
                .thenReturn(Optional.of(event));


        assertThrows(
                IllegalStateException.class,
                () -> consumer.processNextEvent()
        );

        verify(repository, never())
                .markProcessed(anyLong());
    }

    @Test
    void failedNotificationDoesNotMarkEventProcessed() {

        DomainEvent event = new DomainEvent(
                5L, "ACK_OVERDUE", 101L, 501L, "{}");

        when(repository.lockNextEvent())
                .thenReturn(Optional.of(event));

        when(repository.findStaffRecipients())
                .thenReturn(List.of(2L));

        doThrow(new RuntimeException("Database unavailable"))
                .when(repository)
                .createNotification(
                    eq(event), eq(2L), anyString());

        assertThrows(
                RuntimeException.class,
                () -> consumer.processNextEvent()
        );

        verify(repository, never())
                .markProcessed(anyLong());
    }

    @Test
    void missingReporterPayloadIsRejected() {

        DomainEvent event = new DomainEvent(
            6L, "INCIDENT_RESOLVED", 101L, 501L, "{}"
        );

        when(repository.lockNextEvent())
            .thenReturn(Optional.of(event));

        assertThrows(
            IllegalStateException.class,
            () -> consumer.processNextEvent()
        );

        verify(repository, never()).markProcessed(anyLong());
    }

    @Test
    void explicitNullReporterIsSupportedForLegacyIncidents() {

        DomainEvent event = new DomainEvent(
            7L, "INCIDENT_RESOLVED", 101L, 501L,
            "{\"reporterUserId\":null}"
        );

        when(repository.lockNextEvent())
            .thenReturn(Optional.of(event));

        assertTrue(consumer.processNextEvent());

        verify(repository, never()).createNotification(
            any(), anyLong(), anyString()
        );

        verify(repository).markProcessed(7L);
    }

    @Test
    void invalidRecipientIdIsRejected() {

        DomainEvent event = new DomainEvent(
            8L, "ASSIGNMENT_CREATED", 101L, 501L,
            "{\"assigneeUserId\":-1}"
        );

        when(repository.lockNextEvent())
            .thenReturn(Optional.of(event));

        assertThrows(
            IllegalStateException.class,
            () -> consumer.processNextEvent()
        );

        verify(repository, never()).markProcessed(anyLong());
    }

}