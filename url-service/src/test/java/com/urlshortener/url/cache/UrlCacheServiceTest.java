package com.urlshortener.url.cache;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UrlCacheServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    private CircuitBreaker circuitBreaker;
    private UrlCacheService cacheService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        circuitBreaker = CircuitBreaker.of("redisCacheTest", CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50f)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .build());
        cacheService = new UrlCacheService(
                redisTemplate,
                circuitBreaker,
                new CacheConfig.CacheProperties(Duration.ofHours(24), Duration.ofSeconds(60), Duration.ofSeconds(60)),
                Clock.fixed(NOW, ZoneOffset.UTC),
                new SimpleMeterRegistry()
        );
    }

    @Test
    void returnsHitNegativeHitGoneHitAndMiss() {
        when(valueOps.get("url:hit1")).thenReturn("https://example.com");
        when(valueOps.get("url:neg1")).thenReturn(UrlCacheService.NEGATIVE_SENTINEL);
        when(valueOps.get("url:gone1")).thenReturn(UrlCacheService.GONE_SENTINEL);
        when(valueOps.get("url:miss1")).thenReturn(null);

        assertThat(cacheService.get("hit1")).isEqualTo(new UrlCacheService.CacheLookup.Hit("https://example.com"));
        assertThat(cacheService.get("neg1")).isEqualTo(new UrlCacheService.CacheLookup.NegativeHit());
        assertThat(cacheService.get("gone1")).isEqualTo(new UrlCacheService.CacheLookup.GoneHit());
        assertThat(cacheService.get("miss1")).isEqualTo(new UrlCacheService.CacheLookup.Miss());
    }

    @Test
    void capsTtlByExpiryTime() {
        assertThat(cacheService.computeTtl(null)).isEqualTo(Duration.ofHours(24));
        assertThat(cacheService.computeTtl(NOW.plus(Duration.ofHours(2)))).isEqualTo(Duration.ofHours(2));
        assertThat(cacheService.computeTtl(NOW.plus(Duration.ofDays(10)))).isEqualTo(Duration.ofHours(24));
        assertThat(cacheService.computeTtl(NOW.minus(Duration.ofSeconds(5)))).isEqualTo(Duration.ZERO);
    }

    @Test
    void opensCircuitBreakerAndFallsBackToMissWhenRedisIsDown() {
        when(valueOps.get(eq("url:abc123"))).thenThrow(new RedisConnectionFailureException("connection refused"));

        for (int i = 0; i < 4; i++) {
            assertThat(cacheService.get("abc123")).isInstanceOf(UrlCacheService.CacheLookup.Miss.class);
        }
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // Next call short-circuits without hitting Redis again
        assertThat(cacheService.get("abc123")).isInstanceOf(UrlCacheService.CacheLookup.Miss.class);
        verify(valueOps, times(4)).get("url:abc123");
    }
}
