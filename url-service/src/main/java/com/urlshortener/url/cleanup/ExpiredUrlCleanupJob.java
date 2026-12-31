package com.urlshortener.url.cleanup;

import com.urlshortener.url.cache.UrlCacheService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
public class ExpiredUrlCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(ExpiredUrlCleanupJob.class);

    private final JdbcTemplate jdbcTemplate;
    private final UrlCacheService urlCacheService;
    private final int batchSize;
    private final Counter deactivatedCounter;

    public ExpiredUrlCleanupJob(
            JdbcTemplate jdbcTemplate,
            UrlCacheService urlCacheService,
            MeterRegistry meterRegistry,
            @Value("${url-shortener.cleanup.batch-size:1000}") int batchSize
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.urlCacheService = urlCacheService;
        this.batchSize = Math.max(1, batchSize);
        this.deactivatedCounter = Counter.builder("url.cleanup.deactivated").register(meterRegistry);
    }

    @Scheduled(cron = "${url-shortener.cleanup.cron:0 */5 * * * *}")
    @SchedulerLock(name = "deactivateExpiredUrls", lockAtMostFor = "PT4M", lockAtLeastFor = "PT10S")
    @Transactional
    public int deactivateExpiredUrls() {
        int totalDeactivated = 0;
        while (true) {
            List<String> deactivatedCodes = jdbcTemplate.queryForList(
                    """
                    WITH batch AS (
                        SELECT id
                        FROM urls
                        WHERE is_active = TRUE
                          AND expires_at IS NOT NULL
                          AND expires_at <= NOW()
                        ORDER BY expires_at ASC
                        LIMIT ?
                    )
                    UPDATE urls
                    SET is_active = FALSE
                    FROM batch
                    WHERE urls.id = batch.id
                    RETURNING urls.short_code
                    """,
                    String.class,
                    batchSize
            );

            if (deactivatedCodes.isEmpty()) {
                break;
            }
            for (String code : deactivatedCodes) {
                urlCacheService.evict(code);
            }
            totalDeactivated += deactivatedCodes.size();
            deactivatedCounter.increment(deactivatedCodes.size());

            if (deactivatedCodes.size() < batchSize) {
                break;
            }
        }
        if (totalDeactivated > 0) {
            log.info("Deactivated {} expired short URL(s)", totalDeactivated);
        }
        return totalDeactivated;
    }
}
