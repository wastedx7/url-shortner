package com.urlshortener.analytics.stats;

import com.urlshortener.analytics.common.ApiException;
import com.urlshortener.analytics.stats.dto.UrlStatsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StatsServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private OwnershipClient ownershipClient;

    private StatsService statsService;

    @BeforeEach
    void setUp() {
        statsService = new StatsService(
                jdbcTemplate,
                ownershipClient,
                Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"), ZoneOffset.UTC),
                30,
                10
        );
    }

    @Test
    void enforcesOwnerOnlyAndReturnsAggregatedStats() {
        UUID owner = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        when(ownershipClient.fetchOwner("AbC123"))
                .thenReturn(new OwnershipClient.OwnershipResponse("AbC123", owner, true));

        assertThatThrownBy(() -> statsService.getStats("AbC123", stranger, null, null))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.FORBIDDEN);

        when(jdbcTemplate.query(contains("FROM daily_stats"), any(RowMapper.class), any(), any(), any()))
                .thenReturn(List.of(
                        new UrlStatsResponse.DailyClickPoint(LocalDate.parse("2026-12-28"), 3),
                        new UrlStatsResponse.DailyClickPoint(LocalDate.parse("2026-12-29"), 7)
                ));
        when(jdbcTemplate.query(contains("FROM click_events"), any(RowMapper.class), any(), any(), any(), any()))
                .thenReturn(List.of(new UrlStatsResponse.ReferrerStat("https://example.org", 6)));

        UrlStatsResponse stats = statsService.getStats(
                "AbC123",
                owner,
                LocalDate.parse("2026-12-20"),
                LocalDate.parse("2026-12-29")
        );

        assertThat(stats.totalClicks()).isEqualTo(10);
        assertThat(stats.dailySeries()).hasSize(2);
        assertThat(stats.topReferrers()).containsExactly(new UrlStatsResponse.ReferrerStat("https://example.org", 6));
    }

    @Test
    void returns404WhenUrlDoesNotExist() {
        when(ownershipClient.fetchOwner("missing"))
                .thenReturn(new OwnershipClient.OwnershipResponse("missing", null, false));

        assertThatThrownBy(() -> statsService.getStats("missing", UUID.randomUUID(), null, null))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.NOT_FOUND);
    }
}
