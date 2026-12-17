package com.todo.gateway.filters;

import java.lang.reflect.Type;
import java.util.Map;

import javax.crypto.SecretKey;

import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.factory.rewrite.RewriteFunction;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.todo.gateway.crypto.CryptoException;
import com.todo.gateway.crypto.CryptographyHelper;
import com.todo.gateway.crypto.EncryptionKeys;

import reactor.core.publisher.Mono;

/**
 * Turns {"message": "...", "enc_key": "..."} into the plain JSON the client encrypted, and remembers the AES key so the
 * response can be encrypted with it.
 */
@Component
public class RequestBodyDecryptor implements RewriteFunction<String, String> {

    private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() {
    }.getType();

    private final CryptographyHelper cryptographyHelper;
    private final Gson gson;

    public RequestBodyDecryptor(CryptographyHelper cryptographyHelper, Gson gson) {
        this.cryptographyHelper = cryptographyHelper;
        this.gson = gson;
    }

    @Override
    public Publisher<String> apply(ServerWebExchange exchange, String body) {
        if (body == null || body.isBlank()) {
            return Mono.error(new CryptoException(HttpStatus.BAD_REQUEST, "An encrypted request body is required"));
        }

        try {
            Map<String, Object> envelope = gson.fromJson(body, MAP_TYPE);

            if (envelope == null || !(envelope.get("message") instanceof String message)
                    || !(envelope.get("enc_key") instanceof String encKey)) {
                return Mono.error(new CryptoException(HttpStatus.BAD_REQUEST,
                        "The request body must contain \"message\" and \"enc_key\""));
            }

            SecretKey secretKey = cryptographyHelper.decodeSecretKey(encKey);
            EncryptionKeys.remember(exchange, secretKey);

            return Mono.just(cryptographyHelper.decryptAesGcm(message, secretKey));
        } catch (CryptoException e) {
            return Mono.error(e);
        } catch (JsonParseException | ClassCastException e) {
            return Mono.error(new CryptoException(HttpStatus.BAD_REQUEST, "The request body is not valid JSON", e));
        }
    }
}
