package com.artonad.backend.notification;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;

import java.util.List;
import java.util.Optional;

@Service
public class DomainEventConsumer {

    private final DomainEventRepository repository;

    private static final ObjectMapper JSON =
        new ObjectMapper();

    public DomainEventConsumer(
            DomainEventRepository repository) {

        this.repository = repository;
    }

    @Transactional
    public boolean processNextEvent() {

        Optional<DomainEvent> pending =
                repository.lockNextEvent();

        if (pending.isEmpty()) {
            return false;
        }

        DomainEvent event = pending.get();

        try {
            deliver(event);
            return true;
        } catch (RuntimeException ex) {
            throw new EventProcessingException(
                event.eventId(), ex
            );
        }
    }

    public static class EventProcessingException
            extends IllegalStateException {

        private final Long eventId;

        public EventProcessingException(
                Long eventId, Throwable cause) {

            super("Event processing failed: " + eventId, cause);
            this.eventId = eventId;
        }

        public Long eventId() {
            return eventId;
        }
    }

    private void deliver(DomainEvent event) {

        List<Long> recipients;
        String message;

        switch (event.type()) {

            case "ASSIGNMENT_CREATED" -> {
                recipients = recipientsFromPayload(event, "assigneeUserId", false);
                message = "You have a new emergency assignment.";
            }

            case "ASSIGNMENT_CANCELLED" -> {
                recipients = recipientsFromPayload(event, "assigneeUserId", false);
                message = "Your emergency assignment was cancelled.";
            }

            case "ASSIGNMENT_ACCEPTED" -> {
                recipients = repository.findStaffRecipients();
                message = "A responder accepted an assignment.";
            }

            case "ASSIGNMENT_DECLINED" -> {
                recipients = repository.findStaffRecipients();
                message = "A responder declined an assignment.";
            }

            case "ASSIGNMENT_PROGRESS_UPDATED" -> {
                recipients = repository.findStaffRecipients();
                message = "Emergency response progress was updated.";
            }

            case "INCIDENT_RESOLVED" -> {
                recipients = recipientsFromPayload(event, "reporterUserId", true);
                message = "Your reported incident has been resolved.";
            }

            case "ACK_OVERDUE" -> {
                recipients = repository.findStaffRecipients();
                message = "An assignment acknowledgement is overdue.";
            }

            default -> throw new IllegalStateException(
                "Unsupported domain event: " + event.type()
            );
        }

        for (Long recipientId : recipients) {
            repository.createNotification(
                    event, recipientId, message);
        }

        repository.markProcessed(event.eventId());
    }

    private List<Long> recipientsFromPayload(
            DomainEvent event,
            String key,
            boolean allowNull) {

        try {
            JsonNode payload = JSON.readTree(event.payload());

            if (payload == null || !payload.isObject()) {
                throw new IllegalStateException(
                    "Invalid event payload"
                );
            }

            JsonNode value = payload.get(key);

            if (value == null) {
                throw new IllegalStateException(
                    "Missing payload field: " + key
                );
            }

            if (value.isNull() && allowNull) {
                return List.of();
            }

            if (!value.isIntegralNumber()
                    || !value.canConvertToLong()
                    || value.longValue() <= 0) {

                throw new IllegalStateException(
                    "Invalid recipient field: " + key
                );
            }

            return List.of(value.longValue());

        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(
                "Invalid event JSON", ex
            );
        }
    }
}
