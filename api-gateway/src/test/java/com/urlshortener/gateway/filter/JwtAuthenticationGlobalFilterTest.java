package com.urlshortener.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.gateway.security.JwtProperties;
import com.urlshortener.gateway.security.JwtVerifier;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class JwtAuthenticationGlobalFilterTest {

    private static final String SECRET = "gateway-unit-test-secret-key-at-least-32-bytes";
    private static final String ISSUER = "url-shortener-auth";

    private JwtAuthenticationGlobalFilter filter;
    private SecretKey signingKey;

    @BeforeEach
    void setUp() {
        signingKey = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        filter = new JwtAuthenticationGlobalFilter(
                new JwtVerifier(new JwtProperties(SECRET, ISSUER)),
                new ObjectMapper()
        );
    }

    @Test
    void protectedRoutesRejectMissingAndInvalidTokens() {
        GatewayFilterChain chain = exchange -> Mono.empty();

        MockServerWebExchange missing = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/urls").build()
        );
        StepVerifier.create(filter.filter(missing, chain)).verifyComplete();
        assertThat(missing.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        MockServerWebExchange missingStats = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/urls/abc123/stats").build()
        );
        StepVerifier.create(filter.filter(missingStats, chain)).verifyComplete();
        assertThat(missingStats.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        MockServerWebExchange invalidToken = MockServerWebExchange.from(
                MockServerHttpRequest.delete("/api/v1/urls/abc123")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                        .build()
        );
        StepVerifier.create(filter.filter(invalidToken, chain)).verifyComplete();
        assertThat(invalidToken.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void validAccessTokenInjectsVerifiedUserIdAndStripsSpoofedHeader() {
        UUID userId = UUID.randomUUID();
        String token = createToken(userId, "access", Instant.now().plusSeconds(900));

        AtomicReference<String> forwardedUserId = new AtomicReference<>();
        GatewayFilterChain chain = exchange -> {
            forwardedUserId.set(exchange.getRequest().getHeaders().getFirst("X-User-Id"));
            return Mono.empty();
        };

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/urls")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-User-Id", UUID.randomUUID().toString())
                        .build()
        );

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertThat(forwardedUserId.get()).isEqualTo(userId.toString());
    }

    @Test
    void refreshTokenIsRejectedOnProtectedRoutes() {
        String refreshToken = createToken(UUID.randomUUID(), "refresh", Instant.now().plusSeconds(3600));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/urls")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshToken)
                        .build()
        );
        StepVerifier.create(filter.filter(exchange, ex -> Mono.empty())).verifyComplete();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void anonymousPostUrlsPassesWithoutUserIdAndStripsSpoofedHeader() {
        AtomicReference<String> forwardedUserId = new AtomicReference<>("initial");
        GatewayFilterChain chain = exchange -> {
            forwardedUserId.set(exchange.getRequest().getHeaders().getFirst("X-User-Id"));
            return Mono.empty();
        };

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/urls")
                        .header("X-User-Id", UUID.randomUUID().toString())
                        .build()
        );

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();
        assertThat(forwardedUserId.get()).isNull();
    }

    private String createToken(UUID userId, String type, Instant exp) {
        return Jwts.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .claim("type", type)
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(exp))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }
}
