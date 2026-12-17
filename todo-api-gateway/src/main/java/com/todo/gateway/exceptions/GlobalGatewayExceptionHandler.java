package com.todo.gateway.exceptions;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.cloud.gateway.support.NotFoundException;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import com.google.gson.Gson;
import com.todo.gateway.crypto.CryptoException;
import com.todo.gateway.crypto.CryptographyHelper;
import com.todo.gateway.crypto.EncryptionKeys;
import com.todo.gateway.dto.ErrorResponse;
import com.todo.gateway.dto.ResponseDefault;

import reactor.core.publisher.Mono;

/**
 * Writes the gateway's own errors. Like banking-api-gateway's handler, the error is encrypted when the request's AES key
 * is known, and sent as plain JSON when it is not (e.g. enc_key could not be decrypted).
 */
@Component
@Order(-2) // before Spring Boot's DefaultErrorWebExceptionHandler (-1)
public class GlobalGatewayExceptionHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalGatewayExceptionHandler.class);

    private final CryptographyHelper cryptographyHelper;
    private final Gson gson;

    public GlobalGatewayExceptionHandler(CryptographyHelper cryptographyHelper, Gson gson) {
        this.cryptographyHelper = cryptographyHelper;
        this.gson = gson;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }

        HttpStatusCode status;
        String message;

        if (ex instanceof CryptoException cryptoEx) {
            status = cryptoEx.getStatus();
            message = cryptoEx.getMessage();
            log.warn("Rejected {} {}: {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath(),
                    message);
        } else if (ex instanceof NotFoundException) {
            status = HttpStatus.SERVICE_UNAVAILABLE;
            message = "The todo service is not available";
        } else if (ex instanceof ResponseStatusException rse) {
            status = rse.getStatusCode();
            message = rse.getReason() != null ? rse.getReason() : status.toString();
        } else {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
            message = "Unexpected gateway error";
            log.error("Unexpected error on {} {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath(),
                    ex);
        }

        String body = gson.toJson(new ErrorResponse(status.value(), message));

        Optional<String> key = EncryptionKeys.find(exchange);
        if (key.isPresent()) {
            body = gson.toJson(new ResponseDefault(
                    cryptographyHelper.encryptAesGcm(body, cryptographyHelper.secretKeyFromBase64(key.get()))));
        }

        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(bytes)));
    }
}
