package com.artonad.common;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/**
 * Contract error format { "error": "...", "message": "..." } for Dev1's controllers only.
 * The order sits just below IncidentExceptionHandler and above Dev2's global handler.
 */
@RestControllerAdvice(basePackages = {"com.artonad.responder", "com.artonad.assignment", "com.artonad.incident"})
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class DomainExceptionHandler {

    public record Body(String error, String message) {}

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<Body> handleDomain(DomainException ex) {
        return ResponseEntity.status(ex.status()).body(new Body(ex.code(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Body> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .sorted()
                .collect(Collectors.joining("; "));
        return badRequest(message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Body> handleUnreadable(HttpMessageNotReadableException ex) {
        return badRequest("Request body is missing or malformed");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Body> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return badRequest(ex.getName() + " has an invalid value: " + ex.getValue());
    }

    private ResponseEntity<Body> badRequest(String message) {
        return ResponseEntity.badRequest().body(new Body("VALIDATION_FAILED", message));
    }
}