package com.todo.gateway.filters;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.NettyWriteResponseFilter;
import org.springframework.cloud.gateway.filter.factory.rewrite.ModifyResponseBodyGatewayFilterFactory;
import org.springframework.core.Ordered;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/** Encrypts every response body (same order as banking-api-gateway's ResponseTransaformationFilter). */
@Component
public class ResponseEncryptionFilter implements GlobalFilter, Ordered {

    private final boolean cryptoEnabled;
    private final String whitelistRegex;
    private final GatewayFilter encryptBody;

    public ResponseEncryptionFilter(@Value("${crypto.enabled:true}") boolean cryptoEnabled,
            @Value("${crypto.routes.whitelist.regex}") String whitelistRegex,
            ModifyResponseBodyGatewayFilterFactory modifyResponseBody, ResponseBodyEncryptor encryptor) {
        this.cryptoEnabled = cryptoEnabled;
        this.whitelistRegex = whitelistRegex;
        this.encryptBody = modifyResponseBody.apply(new ModifyResponseBodyGatewayFilterFactory.Config()
                .setRewriteFunction(String.class, String.class, encryptor)
                .setNewContentType(MediaType.APPLICATION_JSON_VALUE));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!cryptoEnabled || exchange.getRequest().getPath().value().matches(whitelistRegex)) {
            return chain.filter(exchange);
        }
        return encryptBody.filter(exchange, chain);
    }

    @Override
    public int getOrder() {
        return NettyWriteResponseFilter.WRITE_RESPONSE_FILTER_ORDER - 1;
    }
}
