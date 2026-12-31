package com.urlshortener.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gateway")
public record GatewayProperties(
        ServiceUrls services,
        RateLimits rateLimits
) {
    public record ServiceUrls(String authUrl, String urlUrl, String analyticsUrl) {
    }

    public record RateLimit(int replenishRate, int burstCapacity) {
    }

    public record RateLimits(
            RateLimit auth,
            RateLimit createAnon,
            RateLimit createAuth,
            RateLimit api,
            RateLimit redirect
    ) {
    }
}
