
package com.artonad.backend.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.artonad.backend.resource.ResourceValidationException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResourceValidationException.class)
    public ResponseEntity<Map<String, String>> handleResourceValidation(
            ResourceValidationException ex) {

        return ResponseEntity.badRequest().body(Map.of(
            "error", "VALIDATION_FAILED",
            "message", ex.getMessage()
        ));
    }


    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(
            MethodArgumentNotValidException ex) {

        return ResponseEntity.badRequest().body(Map.of(
            "error", "VALIDATION_FAILED",
            "message", "Invalid request data"
        ));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleInvalidJson(
            HttpMessageNotReadableException ex) {

        return ResponseEntity.badRequest().body(Map.of(
            "error", "INVALID_REQUEST",
            "message", "Invalid or missing JSON request body"
        ));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleResponseStatus(
            ResponseStatusException ex) {

        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());

        String error = status == null
                ? "REQUEST_FAILED"
                : status.name();

        String message = ex.getReason() == null
                ? "Request could not be completed"
                : ex.getReason();

        return ResponseEntity.status(ex.getStatusCode()).body(Map.of(
            "error", error,
            "message", message
        ));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(
            NoResourceFoundException ex) {

        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
            "error", "NOT_FOUND",
            "message", "The requested endpoint does not exist"
        ));
    }
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, String>> handleMethodNotAllowed(
        HttpRequestMethodNotSupportedException ex) {

        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(Map.of(
        "error", "METHOD_NOT_ALLOWED",
        "message", "HTTP method is not supported for this endpoint"
        ));
    }
    @ExceptionHandler({
        MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class
    })
    public ResponseEntity<Map<String, String>> handleInvalidParameter(
            Exception ex) {

        return ResponseEntity.badRequest().body(Map.of(
            "error", "INVALID_REQUEST",
            "message", "Invalid or missing request parameter"
        ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleUnexpected(
            Exception ex) {

        log.error("Unexpected server error", ex);

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of(
                    "error", "INTERNAL_SERVER_ERROR",
                    "message", "An unexpected server error occurred"
                ));
    }
}
