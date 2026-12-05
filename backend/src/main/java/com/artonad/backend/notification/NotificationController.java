package com.artonad.backend.notification;

import jakarta.validation.Valid;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(
            NotificationService service) {

        this.service = service;
    }

    @GetMapping("/me")
    public List<NotificationResponse> getMyNotifications(
            Authentication authentication) {

        Long userId = (Long) authentication.getPrincipal();

        return service.getMyNotifications(userId);
    }

    @PatchMapping("/{id}/read")
    public NotificationResponse markAsRead(
            @PathVariable Long id,
            @Valid @RequestBody NotificationReadRequest request,
            Authentication authentication) {

        Long userId = (Long) authentication.getPrincipal();

        return service.markAsRead(id, userId);
    }
}