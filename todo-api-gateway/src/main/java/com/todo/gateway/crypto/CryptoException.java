package com.todo.gateway.crypto;

import org.springframework.http.HttpStatus;

/** A request the gateway refuses because its encrypted payload is missing or cannot be decrypted. */
public class CryptoException extends RuntimeException {

    private final HttpStatus status;

    public CryptoException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public CryptoException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
