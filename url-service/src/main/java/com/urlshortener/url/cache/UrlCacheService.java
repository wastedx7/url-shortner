package com.urlshortener.url.cache;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Service
public class UrlCacheService {

    private static final Logger log = LoggerFactory.getLogger(UrlCacheService.class);

    public static final String KEY_PREFIX = "url:";
    public static final String NEGATIVE_SENTINEL = "__NEGATIVE__";
    public static final String GONE_SENTINEL = "__GONE__";

    public sealed interface CacheLookup permits CacheLookup.Miss, CacheLookup.Hit, CacheLookup.NegativeHit, CacheLookup.GoneHit {
        record Miss() implements CacheLookup {
        }

        record Hit(String longUrl) implements CacheLookup {
        }

        record NegativeHit() implements CacheLookup {
        }

        record GoneHit() implements CacheLookup {
        }
    }

    private final StringRedisTemplate redisTemplate;
    private final CircuitBreaker circuitBreaker;
    private final CacheConfig.CacheProperties properties;
    private final Clock clock;
    private final Counter hitCounter;
    private final Counter missCounter;
    private final Counter negativeHitCounter;
    private final Counter errorCounter;

    public UrlCacheService(
            StringRedisTemplate redisTemplate,
            CircuitBreaker redisCircuitBreaker,
            CacheConfig.CacheProperties properties,
            Clock clock,
            MeterRegistry meterRegistry
    ) {
        this.redisTemplate = redisTemplate;
        this.circuitBreaker = redisCircuitBreaker;
        this.properties = properties;
        this.clock = clock;
        this.hitCounter = Counter.builder("url.cache.requests").tag("result", "hit").register(meterRegistry);
        this.missCounter = Counter.builder("url.cache.requests").tag("result", "miss").register(meterRegistry);
        this.negativeHitCounter = Counter.builder("url.cache.requests").tag("result", "negative_hit").register(meterRegistry);
        this.errorCounter = Counter.builder("url.cache.requests").tag("result", "error").register(meterRegistry);
    }

    public CacheLookup get(String shortCode) {
        String key = KEY_PREFIX + shortCode;
        try {
            String value = circuitBreaker.executeSupplier(() -> redisTemplate.opsForValue().get(key));
            if (value == null) {
                missCounter.increment();
                return new CacheLookup.Miss();
            }
            if (NEGATIVE_SENTINEL.equals(value)) {
                negativeHitCounter.increment();
                return new CacheLookup.NegativeHit();
            }
            if (GONE_SENTINEL.equals(value)) {
                hitCounter.increment();
                return new CacheLookup.GoneHit();
            }
            hitCounter.increment();
            return new CacheLookup.Hit(value);
        } catch (CallNotPermittedException e) {
            errorCounter.increment();
            log.debug("Redis circuit breaker OPEN; falling back to DB for code={}", shortCode);
            return new CacheLookup.Miss();
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis read failed for code={}; falling back to DB: {}", shortCode, e.getMessage());
            return new CacheLookup.Miss();
        }
    }

    public void putActive(String shortCode, String longUrl, Instant expiresAt) {
        Duration ttl = computeTtl(expiresAt);
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }
        String key = KEY_PREFIX + shortCode;
        safeWrite(() -> redisTemplate.opsForValue().set(key, longUrl, ttl), "putActive", shortCode);
    }

    public void putNegative(String shortCode) {
        String key = KEY_PREFIX + shortCode;
        safeWrite(() -> redisTemplate.opsForValue().set(key, NEGATIVE_SENTINEL, properties.negativeTtl()), "putNegative", shortCode);
    }

    public void putGone(String shortCode) {
        String key = KEY_PREFIX + shortCode;
        safeWrite(() -> redisTemplate.opsForValue().set(key, GONE_SENTINEL, properties.goneTtl()), "putGone", shortCode);
    }

    public void evict(String shortCode) {
        String key = KEY_PREFIX + shortCode;
        safeWrite(() -> redisTemplate.delete(key), "evict", shortCode);
    }

    public Duration computeTtl(Instant expiresAt) {
        Duration defaultTtl = properties.defaultTtl();
        if (expiresAt == null) {
            return defaultTtl;
        }
        Duration remaining = Duration.between(Instant.now(clock), expiresAt);
        if (remaining.isZero() || remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining.compareTo(defaultTtl) < 0 ? remaining : defaultTtl;
    }

    private void safeWrite(Runnable action, String op, String shortCode) {
        try {
            circuitBreaker.executeRunnable(action);
        } catch (CallNotPermittedException e) {
            errorCounter.increment();
            log.debug("Redis circuit breaker OPEN; skipping {} for code={}", op, shortCode);
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis {} failed for code={}: {}", op, shortCode, e.getMessage());
        }
    }
}
