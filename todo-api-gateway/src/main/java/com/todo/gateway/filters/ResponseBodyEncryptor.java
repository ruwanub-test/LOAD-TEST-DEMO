package com.todo.gateway.filters;

import java.util.Optional;

import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.factory.rewrite.RewriteFunction;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import com.google.gson.Gson;
import com.todo.gateway.crypto.CryptographyHelper;
import com.todo.gateway.crypto.EncryptionKeys;
import com.todo.gateway.dto.ResponseDefault;

import reactor.core.publisher.Mono;

/** Wraps the todo app's response as {"message": "<encrypted>"} with the AES key the client sent. */
@Component
public class ResponseBodyEncryptor implements RewriteFunction<String, String> {

    private final CryptographyHelper cryptographyHelper;
    private final Gson gson;

    public ResponseBodyEncryptor(CryptographyHelper cryptographyHelper, Gson gson) {
        this.cryptographyHelper = cryptographyHelper;
        this.gson = gson;
    }

    @Override
    public Publisher<String> apply(ServerWebExchange exchange, String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return Mono.just("");
        }

        Optional<String> key = EncryptionKeys.find(exchange);
        if (key.isEmpty()) {
            // The request was not decrypted (whitelisted path), so there is no key to encrypt with.
            return Mono.just(responseBody);
        }

        String encrypted = cryptographyHelper.encryptAesGcm(responseBody,
                cryptographyHelper.secretKeyFromBase64(key.get()));
        return Mono.just(gson.toJson(new ResponseDefault(encrypted)));
    }
}
