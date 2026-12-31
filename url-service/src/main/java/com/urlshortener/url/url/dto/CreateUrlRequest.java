package com.urlshortener.url.url.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateUrlRequest(
        @NotBlank(message = "longUrl is required")
        @Size(max = 2048, message = "longUrl must be at most 2048 characters")
        String longUrl,
        @Size(min = 3, max = 30, message = "customAlias must be between 3 and 30 characters")
        String customAlias,
        Instant expiresAt
) {
}
