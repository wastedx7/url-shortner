package com.urlshortener.gateway.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

@Configuration
public class GatewayRoutesConfig {

    @Bean
    public RouteLocator routeLocator(
            RouteLocatorBuilder builder,
            GatewayProperties properties,
            @Qualifier("ipKeyResolver") KeyResolver ipKeyResolver,
            @Qualifier("authRateLimiter") RedisRateLimiter authRateLimiter,
            @Qualifier("createAnonRateLimiter") RedisRateLimiter createAnonRateLimiter,
            @Qualifier("createAuthRateLimiter") RedisRateLimiter createAuthRateLimiter,
            @Qualifier("apiRateLimiter") RedisRateLimiter apiRateLimiter,
            @Qualifier("redirectRateLimiter") RedisRateLimiter redirectRateLimiter
    ) {
        var urls = properties.services();
        return builder.routes()
                // OpenAPI docs proxy routes for aggregated Swagger UI
                .route("openapi-auth", r -> r
                        .path("/v3/api-docs/auth")
                        .filters(f -> f.rewritePath("/v3/api-docs/auth", "/v3/api-docs"))
                        .uri(urls.authUrl()))
                .route("openapi-url", r -> r
                        .path("/v3/api-docs/url")
                        .filters(f -> f.rewritePath("/v3/api-docs/url", "/v3/api-docs"))
                        .uri(urls.urlUrl()))
                .route("openapi-analytics", r -> r
                        .path("/v3/api-docs/analytics")
                        .filters(f -> f.rewritePath("/v3/api-docs/analytics", "/v3/api-docs"))
                        .uri(urls.analyticsUrl()))

                // Auth service routes (strict rate limit)
                .route("auth-service", r -> r
                        .order(-10)
                        .path("/api/v1/auth/**")
                        .filters(f -> f.requestRateLimiter(c -> {
                            c.setRateLimiter(authRateLimiter);
                            c.setKeyResolver(ipKeyResolver);
                        }))
                        .uri(urls.authUrl()))

                // Analytics stats sub-path BEFORE general /api/v1/urls/**
                .route("analytics-stats", r -> r
                        .order(-20)
                        .method(HttpMethod.GET)
                        .and()
                        .path("/api/v1/urls/{shortCode}/stats")
                        .filters(f -> f.requestRateLimiter(c -> {
                            c.setRateLimiter(apiRateLimiter);
                            c.setKeyResolver(ipKeyResolver);
                        }))
                        .uri(urls.analyticsUrl()))

                // Authenticated POST /api/v1/urls (higher limit than anonymous)
                .route("url-create-authenticated", r -> r
                        .order(-15)
                        .method(HttpMethod.POST)
                        .and()
                        .path("/api/v1/urls")
                        .and()
                        .header(HttpHeaders.AUTHORIZATION, "Bearer .+")
                        .filters(f -> f.requestRateLimiter(c -> {
                            c.setRateLimiter(createAuthRateLimiter);
                            c.setKeyResolver(ipKeyResolver);
                        }))
                        .uri(urls.urlUrl()))

                // Anonymous POST /api/v1/urls (tighter limit)
                .route("url-create-anonymous", r -> r
                        .order(-12)
                        .method(HttpMethod.POST)
                        .and()
                        .path("/api/v1/urls")
                        .filters(f -> f.requestRateLimiter(c -> {
                            c.setRateLimiter(createAnonRateLimiter);
                            c.setKeyResolver(ipKeyResolver);
                        }))
                        .uri(urls.urlUrl()))

                // Remaining /api/v1/urls/** routes (GET list, DELETE)
                .route("url-management", r -> r
                        .order(-5)
                        .path("/api/v1/urls/**")
                        .filters(f -> f.requestRateLimiter(c -> {
                            c.setRateLimiter(apiRateLimiter);
                            c.setKeyResolver(ipKeyResolver);
                        }))
                        .uri(urls.urlUrl()))

                // Short code redirect route (generous per-IP limit, single segment)
                .route("url-redirect", r -> r
                        .order(10)
                        .method(HttpMethod.GET)
                        .and()
                        .path("/{shortCode:[A-Za-z0-9_-]{3,30}}")
                        .filters(f -> f.requestRateLimiter(c -> {
                            c.setRateLimiter(redirectRateLimiter);
                            c.setKeyResolver(ipKeyResolver);
                        }))
                        .uri(urls.urlUrl()))
                .build();
    }
}
