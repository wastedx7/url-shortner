package com.urlshortener.url.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "url-shortener")
public record ShortUrlProperties(
        String baseUrl,
        IdRangeProperties idRange,
        String scrambleKey,
        int minCodeLength,
        int maxUrlLength,
        List<String> blockedDomains,
        boolean resolveDnsForSsrf,
        List<String> reservedWords
) {
    public record IdRangeProperties(String name, long blockSize) {
    }
}
