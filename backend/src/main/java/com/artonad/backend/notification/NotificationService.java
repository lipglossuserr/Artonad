package com.artonad.backend.notification;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class NotificationService {

    private final NotificationRepository repository;

    public NotificationService(
            NotificationRepository repository) {

        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> getMyNotifications(
            Long userId) {

        return repository.findByRecipient(userId);
    }

    @Transactional
    public NotificationResponse markAsRead(
            Long id, Long userId) {

        int updated = repository.markRead(id, userId);

        if (updated == 0) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Notification not found"
            );
        }

        return repository.findOwned(id, userId)
                .orElseThrow(() ->
                    new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Notification not found"
                    )
                );
    }
}