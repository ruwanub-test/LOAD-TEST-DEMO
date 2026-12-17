package com.todo.gateway.filters;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/** Marks requests that came through the gateway with X-From-Gateway: true. */
@Component
public class GatewayHeaderFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(exchange.mutate()
                .request(exchange.getRequest().mutate().header("X-From-Gateway", "true").build())
                .build());
    }

    @Override
    public int getOrder() {
        return 1; // after decryption (0), long before routing
    }
}
