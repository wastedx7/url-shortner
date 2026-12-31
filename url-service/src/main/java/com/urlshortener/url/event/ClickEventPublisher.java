package com.urlshortener.url.event;

import com.urlshortener.url.common.CorrelationIdFilter;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
public class ClickEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ClickEventPublisher.class);

    private final KafkaTemplate<String, ClickEvent> kafkaTemplate;
    private final IpHasher ipHasher;
    private final Clock clock;
    private final String topic;
    private final Counter publishedCounter;
    private final Counter failedCounter;
    private final ExecutorService executor;

    public ClickEventPublisher(
            KafkaTemplate<String, ClickEvent> kafkaTemplate,
            IpHasher ipHasher,
            Clock clock,
            MeterRegistry meterRegistry,
            @Value("${url-shortener.kafka.click-events-topic:click-events}") String topic
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.ipHasher = ipHasher;
        this.clock = clock;
        this.topic = topic;
        this.publishedCounter = Counter.builder("url.click_events").tag("status", "published").register(meterRegistry);
        this.failedCounter = Counter.builder("url.click_events").tag("status", "failed").register(meterRegistry);
        // Bounded queue with DiscardPolicy ensures Kafka slowness never blocks or slows redirects
        this.executor = new ThreadPoolExecutor(
                2,
                4,
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(10_000),
                r -> {
                    Thread t = new Thread(r, "click-event-publisher");
                    t.setDaemon(true);
                    return t;
                },
                (r, ex) -> failedCounter.increment()
        );
    }

    public void publishAsync(String shortCode, String rawIp, String userAgent, String referrer) {
        String requestId = MDC.get(CorrelationIdFilter.MDC_KEY);
        ClickEvent event = new ClickEvent(
                UUID.randomUUID(),
                shortCode,
                Instant.now(clock),
                ipHasher.hash(rawIp),
                truncate(userAgent, 512),
                truncate(referrer, 1024)
        );
        try {
            executor.submit(() -> sendSafely(event, requestId));
        } catch (RejectedExecutionException e) {
            failedCounter.increment();
            log.warn("Dropped click event for shortCode={} due to saturated publisher queue", shortCode);
        }
    }

    private void sendSafely(ClickEvent event, String requestId) {
        try {
            ProducerRecord<String, ClickEvent> record = new ProducerRecord<>(topic, event.shortCode(), event);
            if (requestId != null) {
                record.headers().add(CorrelationIdFilter.HEADER_NAME, requestId.getBytes(StandardCharsets.UTF_8));
            }
            kafkaTemplate.send(record).whenComplete((result, ex) -> {
                if (ex != null) {
                    failedCounter.increment();
                    log.warn("Failed to publish click event {} for code={}: {}", event.eventId(), event.shortCode(), ex.getMessage());
                } else {
                    publishedCounter.increment();
                }
            });
        } catch (Exception e) {
            failedCounter.increment();
            log.warn("Kafka send threw synchronously for code={}: {}", event.shortCode(), e.getMessage());
        }
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}
