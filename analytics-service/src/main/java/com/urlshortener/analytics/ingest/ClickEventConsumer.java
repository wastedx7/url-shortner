package com.urlshortener.analytics.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.analytics.common.CorrelationIdFilter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class ClickEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(ClickEventConsumer.class);

    private final ObjectMapper objectMapper;
    private final ClickEventIngestService ingestService;

    public ClickEventConsumer(ObjectMapper objectMapper, ClickEventIngestService ingestService) {
        this.objectMapper = objectMapper;
        this.ingestService = ingestService;
    }

    @KafkaListener(
            topics = "${analytics.kafka.click-events-topic:click-events}",
            groupId = "${spring.kafka.consumer.group-id:analytics-service}",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onMessage(ConsumerRecord<String, String> record) {
        Header requestIdHeader = record.headers().lastHeader(CorrelationIdFilter.HEADER_NAME);
        if (requestIdHeader != null && requestIdHeader.value() != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, new String(requestIdHeader.value(), StandardCharsets.UTF_8));
        }
        try {
            ClickEvent event = deserialize(record.value());
            ingestService.ingest(event);
        } finally {
            MDC.remove(CorrelationIdFilter.MDC_KEY);
        }
    }

    private ClickEvent deserialize(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("Empty click event payload");
        }
        try {
            return objectMapper.readValue(payload, ClickEvent.class);
        } catch (JsonProcessingException e) {
            log.warn("Invalid click event JSON routed to DLT: {}", e.getMessage());
            throw new IllegalArgumentException("Malformed click event JSON", e);
        }
    }
}
