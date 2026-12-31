package com.urlshortener.analytics.ingest;

import java.time.Instant;
import java.util.UUID;

public record ClickEvent(
        UUID eventId,
        String shortCode,
        Instant timestamp,
        String ipHash,
        String userAgent,
        String referrer
) {
}
