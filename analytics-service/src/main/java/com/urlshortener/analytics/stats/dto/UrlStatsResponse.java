package com.urlshortener.analytics.stats.dto;

import java.time.LocalDate;
import java.util.List;

public record UrlStatsResponse(
        String shortCode,
        LocalDate from,
        LocalDate to,
        long totalClicks,
        List<DailyClickPoint> dailySeries,
        List<ReferrerStat> topReferrers
) {
    public record DailyClickPoint(LocalDate day, long clicks) {
    }

    public record ReferrerStat(String referrer, long clicks) {
    }
}
