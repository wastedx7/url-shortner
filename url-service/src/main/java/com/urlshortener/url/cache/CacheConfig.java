package com.urlshortener.url.cache;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class CacheConfig {

    @ConfigurationProperties(prefix = "url-shortener.cache")
    public record CacheProperties(
            Duration defaultTtl,
            Duration negativeTtl,
            Duration goneTtl
    ) {
        public CacheProperties {
            if (defaultTtl == null) {
                defaultTtl = Duration.ofHours(24);
            }
            if (negativeTtl == null) {
                negativeTtl = Duration.ofSeconds(60);
            }
            if (goneTtl == null) {
                goneTtl = Duration.ofSeconds(60);
            }
        }
    }

    @Bean
    public CircuitBreaker redisCircuitBreaker(CircuitBreakerRegistry registry) {
        return registry.circuitBreaker("redisCache", CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50f)
                .waitDurationInOpenState(Duration.ofSeconds(15))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build());
    }
}
