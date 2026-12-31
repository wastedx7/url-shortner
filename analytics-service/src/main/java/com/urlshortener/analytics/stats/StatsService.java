package com.urlshortener.analytics.stats;

import com.urlshortener.analytics.common.ApiException;
import com.urlshortener.analytics.stats.dto.UrlStatsResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class StatsService {

    private final JdbcTemplate jdbcTemplate;
    private final OwnershipClient ownershipClient;
    private final Clock clock;
    private final int defaultDays;
    private final int topReferrersLimit;

    public StatsService(
            JdbcTemplate jdbcTemplate,
            OwnershipClient ownershipClient,
            Clock clock,
            @Value("${analytics.stats.default-days:30}") int defaultDays,
            @Value("${analytics.stats.top-referrers-limit:10}") int topReferrersLimit
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.ownershipClient = ownershipClient;
        this.clock = clock;
        this.defaultDays = defaultDays;
        this.topReferrersLimit = topReferrersLimit;
    }

    @Transactional(readOnly = true)
    public UrlStatsResponse getStats(String shortCode, UUID requesterUserId, LocalDate fromParam, LocalDate toParam) {
        if (requesterUserId == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication Required", "Authentication is required to view URL statistics");
        }

        OwnershipClient.OwnershipResponse ownership = ownershipClient.fetchOwner(shortCode);
        if (ownership == null || !ownership.exists()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Short URL Not Found", "No URL found for code: " + shortCode);
        }
        if (ownership.userId() == null || !ownership.userId().equals(requesterUserId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Forbidden", "Only the owner can view statistics for this short URL");
        }

        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate to = (toParam != null) ? toParam : today;
        LocalDate from = (fromParam != null) ? fromParam : to.minusDays(defaultDays - 1L);
        if (from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid Date Range", "'from' date must not be after 'to' date");
        }

        List<UrlStatsResponse.DailyClickPoint> dailySeries = jdbcTemplate.query(
                """
                SELECT day, clicks
                FROM daily_stats
                WHERE short_code = ? AND day BETWEEN ? AND ?
                ORDER BY day ASC
                """,
                (rs, rowNum) -> new UrlStatsResponse.DailyClickPoint(
                        rs.getDate("day").toLocalDate(),
                        rs.getLong("clicks")
                ),
                shortCode,
                Date.valueOf(from),
                Date.valueOf(to)
        );

        long totalClicks = dailySeries.stream().mapToLong(UrlStatsResponse.DailyClickPoint::clicks).sum();

        Instant rangeStart = from.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant rangeEndExclusive = to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<UrlStatsResponse.ReferrerStat> topReferrers = jdbcTemplate.query(
                """
                SELECT COALESCE(NULLIF(referrer, ''), 'direct') AS ref, COUNT(*) AS cnt
                FROM click_events
                WHERE short_code = ? AND clicked_at >= ? AND clicked_at < ?
                GROUP BY ref
                ORDER BY cnt DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new UrlStatsResponse.ReferrerStat(
                        rs.getString("ref"),
                        rs.getLong("cnt")
                ),
                shortCode,
                Timestamp.from(rangeStart),
                Timestamp.from(rangeEndExclusive),
                topReferrersLimit
        );

        return new UrlStatsResponse(shortCode, from, to, totalClicks, dailySeries, topReferrers);
    }
}
