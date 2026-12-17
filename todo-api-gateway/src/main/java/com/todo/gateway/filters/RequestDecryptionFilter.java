package com.todo.gateway.filters;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.factory.rewrite.ModifyRequestBodyGatewayFilterFactory;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/**
 * Decrypts every request body before it is routed (same order, 0, as banking-api-gateway's RequestTransaformationFilter),
 * except for paths matching {@code crypto.routes.whitelist.regex} or when {@code crypto.enabled=false}.
 */
@Component
public class RequestDecryptionFilter implements GlobalFilter, Ordered {

    private final boolean cryptoEnabled;
    private final String whitelistRegex;
    private final GatewayFilter decryptBody;

    public RequestDecryptionFilter(@Value("${crypto.enabled:true}") boolean cryptoEnabled,
            @Value("${crypto.routes.whitelist.regex}") String whitelistRegex,
            ModifyRequestBodyGatewayFilterFactory modifyRequestBody, RequestBodyDecryptor decryptor) {
        this.cryptoEnabled = cryptoEnabled;
        this.whitelistRegex = whitelistRegex;
        this.decryptBody = modifyRequestBody.apply(new ModifyRequestBodyGatewayFilterFactory.Config()
                .setRewriteFunction(String.class, String.class, decryptor));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!cryptoEnabled || exchange.getRequest().getPath().value().matches(whitelistRegex)) {
            return chain.filter(exchange);
        }
        return decryptBody.filter(exchange, chain);
    }

    @Override
    public int getOrder() {
        return 0;
    }
}
