package com.urlshortener.gateway.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class GatewayRateLimitIT {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("gateway.rate-limits.auth.replenish-rate", () -> "1");
        registry.add("gateway.rate-limits.auth.burst-capacity", () -> "2");
        registry.add("management.server.port", () -> "0");
    }

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void enforces429WhenRateLimitIsExceeded() {
        int seen429 = 0;
        for (int i = 0; i < 6; i++) {
            int status = webTestClient.post()
                    .uri("/api/v1/auth/login")
                    .header("X-Forwarded-For", "203.0.113.10")
                    .exchange()
                    .returnResult(String.class)
                    .getStatus()
                    .value();
            if (status == 429) {
                seen429++;
            }
        }
        org.assertj.core.api.Assertions.assertThat(seen429).isGreaterThanOrEqualTo(1);
    }

    @Test
    void rejectsProtectedEndpointWithoutJwtAtGateway() {
        webTestClient.get()
                .uri("/api/v1/urls")
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
