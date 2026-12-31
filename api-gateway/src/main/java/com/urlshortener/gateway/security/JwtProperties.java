package com.urlshortener.gateway.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gateway.jwt")
public record JwtProperties(String secret, String issuer) {
}
