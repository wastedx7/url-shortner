package com.urlshortener.url.url.dto;

import java.util.UUID;

public record UrlOwnerResponse(
        String shortCode,
        UUID userId,
        boolean exists
) {
}
