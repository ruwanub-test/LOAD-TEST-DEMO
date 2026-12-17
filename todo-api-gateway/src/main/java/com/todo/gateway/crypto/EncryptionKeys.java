package com.todo.gateway.crypto;

import java.util.Base64;
import java.util.Optional;

import javax.crypto.SecretKey;

import org.springframework.web.server.ServerWebExchange;

/**
 * Keeps the AES key of the current request on the exchange, so every answer - including errors the gateway writes
 * itself - can be encrypted with it. Same idea as banking-api-gateway's EncryptionKeys.
 */
public final class EncryptionKeys {

    public static final String ATTRIBUTE = "todo.gateway.encryptionKey";

    private EncryptionKeys() {
    }

    public static void remember(ServerWebExchange exchange, SecretKey key) {
        exchange.getAttributes().put(ATTRIBUTE, Base64.getEncoder().encodeToString(key.getEncoded()));
    }

    /** The request's AES key as base64, or empty when the request was not decrypted. */
    public static Optional<String> find(ServerWebExchange exchange) {
        Object key = exchange.getAttribute(ATTRIBUTE);
        return key instanceof String s && !s.isBlank() ? Optional.of(s) : Optional.empty();
    }
}
