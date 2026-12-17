package com.todo.gateway.filters;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.StringJoiner;
import java.util.stream.Collectors;

import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Route filter "HttpMethodTransformationGetFilter" (same name and purpose as in banking-api-gateway): the client sends an
 * encrypted POST, and after decryption the JSON fields become query parameters of a GET to the todo app. It runs only
 * on the routes that list it under "filters" in application.yml.
 *
 * <p>Decrypted body {"page":0,"size":20} on POST /api/v1/todos/due becomes GET /api/v1/todos/due?page=0&size=20.
 * An empty body or {} becomes a GET with no query.
 */
@Component
public class HttpMethodTransformationGetFilter extends AbstractGatewayFilterFactory<HttpMethodTransformationGetFilter.Config> {

    private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() {
    }.getType();

    private final Gson gson;

    public HttpMethodTransformationGetFilter(Gson gson) {
        super(Config.class);
        this.gson = gson;
    }

    @Override
    public String name() {
        return "HttpMethodTransformationGetFilter";
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> DataBufferUtils.join(exchange.getRequest().getBody())
                .map(HttpMethodTransformationGetFilter::readAndRelease)
                .defaultIfEmpty("")
                .flatMap(body -> {
                    ServerHttpRequest original = exchange.getRequest();
                    URI uri = withQuery(original.getURI(), toQuery(body));

                    ServerHttpRequest asGet = original.mutate()
                            .method(HttpMethod.GET)
                            .uri(uri)
                            .headers(h -> {
                                h.remove(HttpHeaders.CONTENT_LENGTH);
                                h.remove(HttpHeaders.CONTENT_TYPE);
                                h.remove(HttpHeaders.TRANSFER_ENCODING);
                            })
                            .build();

                    ServerHttpRequest withoutBody = new ServerHttpRequestDecorator(asGet) {
                        @Override
                        public Flux<DataBuffer> getBody() {
                            return Flux.empty();
                        }
                    };

                    return chain.filter(exchange.mutate().request(withoutBody).build());
                });
    }

    /** No settings: the filter is used as just "- HttpMethodTransformationGetFilter". */
    public static class Config {
    }

    private static String readAndRelease(DataBuffer buffer) {
        try {
            return buffer.toString(StandardCharsets.UTF_8);
        } finally {
            DataBufferUtils.release(buffer);
        }
    }

    private String toQuery(String body) {
        if (body.isBlank()) {
            return "";
        }
        Map<String, Object> params = gson.fromJson(body, MAP_TYPE);
        if (params == null || params.isEmpty()) {
            return "";
        }

        StringJoiner query = new StringJoiner("&");
        params.forEach((name, value) -> {
            if (value != null) {
                query.add(encode(name) + "=" + encode(asText(value)));
            }
        });
        return query.toString();
    }

    private String asText(Object value) {
        if (value instanceof Collection<?> list) {
            // ["a","b"] -> a,b  (the banking gateway joins arrays with a comma too)
            return list.stream().map(this::asText).collect(Collectors.joining(","));
        }
        if (value instanceof Double d && d == Math.rint(d) && !Double.isInfinite(d)) {
            return String.valueOf(d.longValue()); // Gson reads 20 as 20.0
        }
        if (value instanceof Map<?, ?>) {
            return gson.toJson(value);
        }
        return String.valueOf(value);
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static URI withQuery(URI uri, String query) {
        if (query.isEmpty()) {
            return uri;
        }
        String base = uri.toString();
        return URI.create(base + (uri.getRawQuery() == null ? "?" : "&") + query);
    }
}
