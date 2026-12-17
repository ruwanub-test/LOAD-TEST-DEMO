package com.todo.gateway.dto;

/** The encrypted envelope sent back to clients: {"message": "<base64 IV + AES-GCM ciphertext>"}. */
public class ResponseDefault {

    private String message;

    public ResponseDefault() {
    }

    public ResponseDefault(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
