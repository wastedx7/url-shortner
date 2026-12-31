package com.urlshortener.url.url.dto;

import java.time.Instant;

public record UrlSummaryResponse(
        String shortCode,
        String shortUrl,
        String longUrl,
        Instant createdAt,
        Instant expiresAt,
        boolean active
) {
}
