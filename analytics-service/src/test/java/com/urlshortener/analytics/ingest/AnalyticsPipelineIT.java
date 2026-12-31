package com.urlshortener.analytics.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.analytics.stats.OwnershipClient;
import com.urlshortener.analytics.stats.dto.UrlStatsResponse;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class AnalyticsPipelineIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("analytics_db")
            .withUsername("analytics_user")
            .withPassword("analytics_pass");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TestRestTemplate restTemplate;

    @MockitoBean
    private OwnershipClient ownershipClient;

    @Test
    void consumesClickEventsIdempotentlyRoutesPoisonToDltAndServesStats() throws Exception {
        String code = "itCode1";
        UUID owner = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        when(ownershipClient.fetchOwner(code)).thenReturn(new OwnershipClient.OwnershipResponse(code, owner, true));

        ClickEvent event = new ClickEvent(eventId, code, Instant.now(), "hash123", "Mozilla/5.0", "https://github.com");
        String json = objectMapper.writeValueAsString(event);

        // Publish same event twice -> must count only once
        kafkaTemplate.send("click-events", code, json).get();
        kafkaTemplate.send("click-events", code, json).get();
        // Publish malformed JSON -> must land in click-events.DLT
        kafkaTemplate.send("click-events", code, "{not-valid-json").get();

        // Wait up to 10s for consumer processing
        long deadline = System.currentTimeMillis() + 10_000;
        Integer rawCount = 0;
        while (System.currentTimeMillis() < deadline) {
            rawCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM click_events WHERE short_code = ?",
                    Integer.class,
                    code
            );
            if (rawCount != null && rawCount >= 1) {
                break;
            }
            Thread.sleep(200);
        }
        assertThat(rawCount).isEqualTo(1);

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-User-Id", owner.toString());
        ResponseEntity<UrlStatsResponse> statsResp = restTemplate.exchange(
                "/api/v1/urls/" + code + "/stats",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                UrlStatsResponse.class
        );
        assertThat(statsResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(statsResp.getBody().totalClicks()).isEqualTo(1);
        assertThat(statsResp.getBody().topReferrers()).isNotEmpty();

        // Verify malformed message landed in DLT
        Map<String, Object> consumerProps = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class
        );
        try (KafkaConsumer<String, String> dltConsumer = new KafkaConsumer<>(consumerProps)) {
            dltConsumer.subscribe(List.of("click-events.DLT"));
            ConsumerRecords<String, String> records = dltConsumer.poll(Duration.ofSeconds(10));
            assertThat(records.count()).isGreaterThanOrEqualTo(1);
        }
    }
}
