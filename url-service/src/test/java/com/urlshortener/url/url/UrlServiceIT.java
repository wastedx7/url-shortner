package com.urlshortener.url.url;

import com.urlshortener.url.cache.UrlCacheService;
import com.urlshortener.url.common.ShortUrlProperties;
import com.urlshortener.url.shortcode.FeistelScrambler;
import com.urlshortener.url.shortcode.IdRangeRepository;
import com.urlshortener.url.shortcode.RangeBase62Generator;
import com.urlshortener.url.shortcode.ShortCodeGenerator;
import com.urlshortener.url.url.dto.CreateUrlRequest;
import com.urlshortener.url.url.dto.CreateUrlResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class UrlServiceIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("url_db")
            .withUsername("url_user")
            .withPassword("url_pass");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("url-shortener.resolve-dns-for-ssrf", () -> "false");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private IdRangeRepository idRangeRepository;

    @Autowired
    private ShortUrlProperties properties;

    @Test
    void createRedirectCacheMissThenHitAndSoftDeleteInvalidatesCache() {
        UUID owner = UUID.randomUUID();
        HttpHeaders ownerHeaders = new HttpHeaders();
        ownerHeaders.set("X-User-Id", owner.toString());

        CreateUrlRequest createReq = new CreateUrlRequest("https://example.com/it-target", null, Instant.now().plusSeconds(3600));
        ResponseEntity<CreateUrlResponse> created = restTemplate.exchange(
                "/api/v1/urls",
                HttpMethod.POST,
                new HttpEntity<>(createReq, ownerHeaders),
                CreateUrlResponse.class
        );

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String code = created.getBody().shortCode();
        assertThat(code.length()).isGreaterThanOrEqualTo(6);
        assertThat(redisTemplate.opsForValue().get(UrlCacheService.KEY_PREFIX + code)).isNull();

        // First redirect populates cache (302) — disable auto-follow
        RestTemplate noFollow = new RestTemplate(new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
                super.prepareConnection(connection, httpMethod);
                connection.setInstanceFollowRedirects(false);
            }
        });
        noFollow.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(org.springframework.http.client.ClientHttpResponse response) {
                return false;
            }
        });
        String baseUrl = restTemplate.getRootUri();
        ResponseEntity<Void> firstRedirect = noFollow.getForEntity(baseUrl + "/" + code, Void.class);
        assertThat(firstRedirect.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(firstRedirect.getHeaders().getLocation()).hasToString("https://example.com/it-target");
        assertThat(redisTemplate.opsForValue().get(UrlCacheService.KEY_PREFIX + code))
                .isEqualTo("https://example.com/it-target");

        // Soft delete by wrong owner -> 403
        HttpHeaders wrongOwner = new HttpHeaders();
        wrongOwner.set("X-User-Id", UUID.randomUUID().toString());
        ResponseEntity<String> forbidden = restTemplate.exchange(
                "/api/v1/urls/" + code,
                HttpMethod.DELETE,
                new HttpEntity<>(wrongOwner),
                String.class
        );
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // Soft delete by owner -> 204 and invalidates Redis cache
        ResponseEntity<Void> deleted = restTemplate.exchange(
                "/api/v1/urls/" + code,
                HttpMethod.DELETE,
                new HttpEntity<>(ownerHeaders),
                Void.class
        );
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(redisTemplate.opsForValue().get(UrlCacheService.KEY_PREFIX + code)).isNull();

        // Subsequent redirect returns 410 Gone
        ResponseEntity<String> gone = restTemplate.getForEntity("/" + code, String.class);
        assertThat(gone.getStatusCode()).isEqualTo(HttpStatus.GONE);
    }

    @Test
    void unknownCodeIsNegativelyCachedAndDuplicateAliasReturns409() {
        String missing = "noSuchCode999";
        ResponseEntity<String> notFound = restTemplate.getForEntity("/" + missing, String.class);
        assertThat(notFound.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(redisTemplate.opsForValue().get(UrlCacheService.KEY_PREFIX + missing))
                .isEqualTo(UrlCacheService.NEGATIVE_SENTINEL);

        String alias = "it-alias-" + UUID.randomUUID().toString().substring(0, 6);
        CreateUrlRequest req = new CreateUrlRequest("https://example.com/one", alias, null);
        assertThat(restTemplate.postForEntity("/api/v1/urls", req, CreateUrlResponse.class).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(restTemplate.postForEntity("/api/v1/urls", req, String.class).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void concurrentRangeAllocationAcrossTwoInstancesProducesNoDuplicates() throws InterruptedException {
        FeistelScrambler scrambler = new FeistelScrambler(properties.scrambleKey());
        RangeBase62Generator instanceA = new RangeBase62Generator(idRangeRepository, scrambler, "url_short_code", 25, 6);
        RangeBase62Generator instanceB = new RangeBase62Generator(idRangeRepository, scrambler, "url_short_code", 25, 6);

        Set<Long> ids = ConcurrentHashMap.newKeySet();
        Set<String> codes = ConcurrentHashMap.newKeySet();
        int perInstance = 200;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            executor.submit(() -> runGenerator(instanceA, perInstance, ids, codes, start, done));
            executor.submit(() -> runGenerator(instanceB, perInstance, ids, codes, start, done));
            start.countDown();
            done.await();
        }

        assertThat(ids).hasSize(perInstance * 2);
        assertThat(codes).hasSize(perInstance * 2);
    }

    private static void runGenerator(
            RangeBase62Generator generator,
            int count,
            Set<Long> ids,
            Set<String> codes,
            CountDownLatch start,
            CountDownLatch done
    ) {
        try {
            start.await();
            for (int i = 0; i < count; i++) {
                ShortCodeGenerator.GeneratedCode code = generator.nextCode();
                ids.add(code.id());
                codes.add(code.shortCode());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            done.countDown();
        }
    }
}
