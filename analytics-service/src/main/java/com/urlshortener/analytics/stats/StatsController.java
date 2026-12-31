package com.urlshortener.analytics.stats;

import com.urlshortener.analytics.common.ApiException;
import com.urlshortener.analytics.stats.dto.UrlStatsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/urls")
@Tag(name = "Analytics", description = "Click statistics and referrer breakdown")
public class StatsController {

    private static final String USER_ID_HEADER = "X-User-Id";

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/{shortCode}/stats")
    @Operation(summary = "Get click statistics for a short URL (owner only)", security = @SecurityRequirement(name = "bearerAuth"))
    public UrlStatsResponse getStats(
            @PathVariable String shortCode,
            @RequestHeader(value = USER_ID_HEADER, required = false) String userIdHeader,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        UUID userId = parseUserId(userIdHeader);
        return statsService.getStats(shortCode, userId, from, to);
    }

    private UUID parseUserId(String userIdHeader) {
        if (!StringUtils.hasText(userIdHeader)) {
            return null;
        }
        try {
            return UUID.fromString(userIdHeader.trim());
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid User Header", "X-User-Id header must be a valid UUID");
        }
    }
}
