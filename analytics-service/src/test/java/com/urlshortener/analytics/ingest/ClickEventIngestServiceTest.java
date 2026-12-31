package com.urlshortener.analytics.ingest;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClickEventIngestServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private ClickEventIngestService service;

    @BeforeEach
    void setUp() {
        service = new ClickEventIngestService(jdbcTemplate, new SimpleMeterRegistry());
    }

    @Test
    void insertsNewEventAndUpsertsDailyStats() {
        UUID eventId = UUID.randomUUID();
        ClickEvent event = new ClickEvent(eventId, "AbC123", Instant.parse("2026-12-29T10:15:00Z"), "abc123hash", "curl/8.0", "https://news.ycombinator.com");

        when(jdbcTemplate.update(contains("INSERT INTO click_events"), eq(eventId), eq("AbC123"), any(Timestamp.class), eq("abc123hash"), eq("curl/8.0"), eq("https://news.ycombinator.com")))
                .thenReturn(1);

        assertThat(service.ingest(event)).isTrue();
        verify(jdbcTemplate).update(contains("INSERT INTO daily_stats"), eq("AbC123"), eq(Date.valueOf("2026-12-29")));
    }

    @Test
    void skipsDailyStatsUpdateForDuplicateEventId() {
        UUID eventId = UUID.randomUUID();
        ClickEvent event = new ClickEvent(eventId, "AbC123", Instant.parse("2026-12-29T10:15:00Z"), "abc123hash", "curl/8.0", null);

        when(jdbcTemplate.update(contains("INSERT INTO click_events"), any(Object[].class))).thenReturn(0);

        assertThat(service.ingest(event)).isFalse();
        verify(jdbcTemplate, never()).update(contains("INSERT INTO daily_stats"), any(Object[].class));
    }

    @Test
    void rejectsMalformedEvents() {
        ClickEvent missingId = new ClickEvent(null, "abc123", Instant.now(), "hash", null, null);
        assertThatThrownBy(() -> service.ingest(missingId))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
