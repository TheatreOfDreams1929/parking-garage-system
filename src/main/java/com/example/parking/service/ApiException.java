package com.example.parking.service;

import org.springframework.http.HttpStatus;

/**
 * A business error that maps directly to an HTTP status (400, 403, 404 or 409).
 * Created through the static helpers below; ErrorHandler turns it into the JSON error response.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    private ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** 400 - the input itself is invalid. */
    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    /** 404 - something referenced does not exist. */
    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, message);
    }

    /** 403 - the action is switched off. */
    public static ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, message);
    }

    /** 409 - input is valid but the current state does not allow it (duplicate, garage full...). */
    public static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message);
    }

    public HttpStatus getStatus() {
        return status;
    }
}
