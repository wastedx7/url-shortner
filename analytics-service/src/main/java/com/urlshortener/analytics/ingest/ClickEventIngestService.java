package com.urlshortener.analytics.ingest;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Service
public class ClickEventIngestService {

    private static final Logger log = LoggerFactory.getLogger(ClickEventIngestService.class);

    private final JdbcTemplate jdbcTemplate;
    private final Counter ingestedCounter;
    private final Counter duplicateCounter;

    public ClickEventIngestService(JdbcTemplate jdbcTemplate, MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.ingestedCounter = Counter.builder("analytics.click_events").tag("result", "ingested").register(meterRegistry);
        this.duplicateCounter = Counter.builder("analytics.click_events").tag("result", "duplicate").register(meterRegistry);
    }

    @Transactional
    public boolean ingest(ClickEvent event) {
        validate(event);
        int inserted = jdbcTemplate.update(
                """
                INSERT INTO click_events (event_id, short_code, clicked_at, ip_hash, user_agent, referrer)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """,
                event.eventId(),
                event.shortCode(),
                Timestamp.from(event.timestamp()),
                event.ipHash(),
                event.userAgent(),
                event.referrer()
        );
        if (inserted == 0) {
            duplicateCounter.increment();
            log.debug("Skipping duplicate click event {}", event.eventId());
            return false;
        }

        LocalDate utcDay = event.timestamp().atZone(ZoneOffset.UTC).toLocalDate();
        jdbcTemplate.update(
                """
                INSERT INTO daily_stats (short_code, day, clicks)
                VALUES (?, ?, 1)
                ON CONFLICT (short_code, day)
                DO UPDATE SET clicks = daily_stats.clicks + 1
                """,
                event.shortCode(),
                Date.valueOf(utcDay)
        );
        ingestedCounter.increment();
        return true;
    }

    private static void validate(ClickEvent event) {
        if (event == null || event.eventId() == null) {
            throw new IllegalArgumentException("eventId is required");
        }
        if (event.shortCode() == null || event.shortCode().isBlank()) {
            throw new IllegalArgumentException("shortCode is required");
        }
        if (event.timestamp() == null) {
            throw new IllegalArgumentException("timestamp is required");
        }
        if (event.ipHash() == null || event.ipHash().isBlank()) {
            throw new IllegalArgumentException("ipHash is required");
        }
    }
}
