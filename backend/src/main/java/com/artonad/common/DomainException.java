package com.artonad.common;

import org.springframework.http.HttpStatus;

/** One exception type for every expected failure. The code goes into {"error": "..."}. */
public class DomainException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    private DomainException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static DomainException invalid(String message)   { return new DomainException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message); }
    public static DomainException forbidden(String message) { return new DomainException(HttpStatus.FORBIDDEN, "FORBIDDEN", message); }
    public static DomainException notFound(String message)  { return new DomainException(HttpStatus.NOT_FOUND, "NOT_FOUND", message); }
    public static DomainException conflict(String message)  { return new DomainException(HttpStatus.CONFLICT, "CONFLICT", message); }

    public HttpStatus status() { return status; }
    public String code()       { return code; }
}