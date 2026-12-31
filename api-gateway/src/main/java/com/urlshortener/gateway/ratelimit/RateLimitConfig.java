package com.urlshortener.gateway.ratelimit;

import com.urlshortener.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

@Configuration
public class RateLimitConfig {

    @Bean
    @Primary
    public KeyResolver ipKeyResolver() {
        return exchange -> {
            String forwardedFor = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
            if (forwardedFor != null && !forwardedFor.isBlank()) {
                return Mono.just(forwardedFor.split(",")[0].trim());
            }
            InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
            String ip = (remote != null && remote.getAddress() != null)
                    ? remote.getAddress().getHostAddress()
                    : "unknown";
            return Mono.just(ip);
        };
    }

    @Bean
    public RedisRateLimiter authRateLimiter(GatewayProperties properties) {
        var cfg = properties.rateLimits().auth();
        return new RedisRateLimiter(cfg.replenishRate(), cfg.burstCapacity(), 1);
    }

    @Bean
    public RedisRateLimiter createAnonRateLimiter(GatewayProperties properties) {
        var cfg = properties.rateLimits().createAnon();
        return new RedisRateLimiter(cfg.replenishRate(), cfg.burstCapacity(), 1);
    }

    @Bean
    public RedisRateLimiter createAuthRateLimiter(GatewayProperties properties) {
        var cfg = properties.rateLimits().createAuth();
        return new RedisRateLimiter(cfg.replenishRate(), cfg.burstCapacity(), 1);
    }

    @Bean
    public RedisRateLimiter apiRateLimiter(GatewayProperties properties) {
        var cfg = properties.rateLimits().api();
        return new RedisRateLimiter(cfg.replenishRate(), cfg.burstCapacity(), 1);
    }

    @Bean
    @Primary
    public RedisRateLimiter redirectRateLimiter(GatewayProperties properties) {
        var cfg = properties.rateLimits().redirect();
        return new RedisRateLimiter(cfg.replenishRate(), cfg.burstCapacity(), 1);
    }
}
