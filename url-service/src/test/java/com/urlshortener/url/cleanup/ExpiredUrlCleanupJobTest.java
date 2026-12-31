package com.urlshortener.url.cleanup;

import com.urlshortener.url.cache.UrlCacheService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpiredUrlCleanupJobTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private UrlCacheService urlCacheService;

    @Test
    void deactivatesExpiredUrlsInBatchesAndEvictsCache() {
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), eq(2)))
                .thenReturn(List.of("exp001", "exp002"))
                .thenReturn(List.of("exp003"));

        ExpiredUrlCleanupJob job = new ExpiredUrlCleanupJob(
                jdbcTemplate,
                urlCacheService,
                new SimpleMeterRegistry(),
                2
        );

        int count = job.deactivateExpiredUrls();

        assertThat(count).isEqualTo(3);
        verify(urlCacheService).evict("exp001");
        verify(urlCacheService).evict("exp002");
        verify(urlCacheService).evict("exp003");
    }
}
