package com.urlshortener.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.gateway.security.JwtVerifier;
import io.jsonwebtoken.JwtException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class JwtAuthenticationGlobalFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationGlobalFilter.class);
    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtVerifier jwtVerifier;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationGlobalFilter(JwtVerifier jwtVerifier, ObjectMapper objectMapper) {
        this.jwtVerifier = jwtVerifier;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();
        HttpMethod method = request.getMethod();

        // Always strip client-supplied X-User-Id to prevent identity spoofing
        ServerHttpRequest.Builder requestBuilder = request.mutate()
                .headers(headers -> headers.remove(USER_ID_HEADER));

        boolean requiresAuth = isProtectedRoute(method, path);
        boolean optionalAuth = isOptionalAuthRoute(method, path);

        if (!requiresAuth && !optionalAuth) {
            return chain.filter(exchange.mutate().request(requestBuilder.build()).build());
        }

        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(authHeader)) {
            if (requiresAuth) {
                return writeUnauthorized(exchange, "Missing Authorization Bearer token");
            }
            return chain.filter(exchange.mutate().request(requestBuilder.build()).build());
        }

        if (!authHeader.startsWith(BEARER_PREFIX)) {
            return writeUnauthorized(exchange, "Authorization header must start with 'Bearer '");
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        try {
            UUID userId = jwtVerifier.verifyAndExtractUserId(token);
            requestBuilder.headers(headers -> headers.set(USER_ID_HEADER, userId.toString()));
            return chain.filter(exchange.mutate().request(requestBuilder.build()).build());
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("Rejected JWT on {} {}: {}", method, path, e.getMessage());
            return writeUnauthorized(exchange, "Invalid or expired JWT access token");
        }
    }

    private boolean isProtectedRoute(HttpMethod method, String path) {
        if (method == HttpMethod.GET && path.equals("/api/v1/urls")) {
            return true;
        }
        if (method == HttpMethod.DELETE && path.startsWith("/api/v1/urls/")) {
            return true;
        }
        return method == HttpMethod.GET && path.matches("^/api/v1/urls/[^/]+/stats$");
    }

    private boolean isOptionalAuthRoute(HttpMethod method, String path) {
        return method == HttpMethod.POST && path.equals("/api/v1/urls");
    }

    private Mono<Void> writeUnauthorized(ServerWebExchange exchange, String detail) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");

        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "https://url-shortener.local/errors/401");
        problem.put("title", "Unauthorized");
        problem.put("status", 401);
        problem.put("detail", detail);
        problem.put("instance", exchange.getRequest().getURI().getPath());
        problem.put("timestamp", Instant.now().toString());
        String requestId = exchange.getResponse().getHeaders().getFirst(CorrelationIdGlobalFilter.HEADER_NAME);
        if (requestId != null) {
            problem.put("requestId", requestId);
        }

        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(problem);
        } catch (Exception e) {
            bytes = ("{\"title\":\"Unauthorized\",\"status\":401,\"detail\":\"" + detail + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
