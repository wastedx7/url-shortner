package com.urlshortener.url.shortcode;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RangeBase62GeneratorTest {

    @Test
    void fetchesNextBlockWhenExhaustedAndProducesUniqueCodes() {
        IdRangeRepository repository = mock(IdRangeRepository.class);
        AtomicLong cursor = new AtomicLong(1);
        when(repository.allocateRange(eq("url_short_code"), eq(5L))).thenAnswer(inv -> {
            long start = cursor.getAndAdd(5L);
            return new IdRangeRepository.IdRange(start, start + 5L);
        });

        RangeBase62Generator generator = new RangeBase62Generator(
                repository,
                new FeistelScrambler("range-test-secret"),
                "url_short_code",
                5L,
                6
        );

        Set<Long> ids = ConcurrentHashMap.newKeySet();
        Set<String> codes = ConcurrentHashMap.newKeySet();
        for (int i = 0; i < 12; i++) {
            ShortCodeGenerator.GeneratedCode code = generator.nextCode();
            assertThat(code.shortCode().length()).isGreaterThanOrEqualTo(6);
            assertThat(ids.add(code.id())).isTrue();
            assertThat(codes.add(code.shortCode())).isTrue();
        }

        assertThat(ids).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L);
        verify(repository, times(3)).allocateRange("url_short_code", 5L);
    }

    @Test
    void concurrentCallsProduceNoDuplicateIdsOrCodes() throws InterruptedException {
        IdRangeRepository repository = mock(IdRangeRepository.class);
        AtomicLong cursor = new AtomicLong(1);
        when(repository.allocateRange(eq("url_short_code"), anyLong())).thenAnswer(inv -> {
            long size = inv.getArgument(1);
            long start = cursor.getAndAdd(size);
            return new IdRangeRepository.IdRange(start, start + size);
        });

        RangeBase62Generator generator = new RangeBase62Generator(
                repository,
                new FeistelScrambler("concurrent-test-secret"),
                "url_short_code",
                50L,
                6
        );

        int threads = 8;
        int perThread = 200;
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        Set<String> codes = ConcurrentHashMap.newKeySet();
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threads);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) {
                executor.submit(() -> {
                    try {
                        startLatch.await();
                        for (int i = 0; i < perThread; i++) {
                            ShortCodeGenerator.GeneratedCode code = generator.nextCode();
                            ids.add(code.id());
                            codes.add(code.shortCode());
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }
            startLatch.countDown();
            doneLatch.await();
        }

        int expected = threads * perThread;
        assertThat(ids).hasSize(expected);
        assertThat(codes).hasSize(expected);
    }
}
