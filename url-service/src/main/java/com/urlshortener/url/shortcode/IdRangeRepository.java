package com.urlshortener.url.shortcode;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class IdRangeRepository {

    public record IdRange(long startInclusive, long endExclusive) {
    }

    private final JdbcTemplate jdbcTemplate;

    public IdRangeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public IdRange allocateRange(String rangeName, long blockSize) {
        if (blockSize <= 0) {
            throw new IllegalArgumentException("Block size must be positive: " + blockSize);
        }
        Long start = jdbcTemplate.queryForObject(
                """
                UPDATE id_ranges
                SET next_start = next_start + ?
                WHERE name = ?
                RETURNING next_start - ?
                """,
                Long.class,
                blockSize,
                rangeName,
                blockSize
        );
        if (start == null) {
            throw new IllegalStateException("id_ranges row not found for name: " + rangeName);
        }
        return new IdRange(start, start + blockSize);
    }
}
