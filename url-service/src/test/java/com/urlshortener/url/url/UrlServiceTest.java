package com.urlshortener.url.url;

import com.urlshortener.url.cache.UrlCacheService;
import com.urlshortener.url.common.ApiException;
import com.urlshortener.url.common.ShortUrlProperties;
import com.urlshortener.url.shortcode.ReservedWords;
import com.urlshortener.url.shortcode.ShortCodeGenerator;
import com.urlshortener.url.url.dto.CreateUrlRequest;
import com.urlshortener.url.url.dto.CreateUrlResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-29T12:00:00Z");

    @Mock
    private UrlRepository urlRepository;

    @Mock
    private ShortCodeGenerator shortCodeGenerator;

    @Mock
    private UrlCacheService urlCacheService;

    private UrlService urlService;

    @BeforeEach
    void setUp() {
        ShortUrlProperties props = new ShortUrlProperties(
                "https://sho.rt/",
                new ShortUrlProperties.IdRangeProperties("url_short_code", 10_000),
                "test-scramble-key",
                6,
                2048,
                List.of(),
                true,
                List.of("api", "admin", "health")
        );
        UrlValidator validator = new UrlValidator(
                props,
                new ReservedWords(props),
                host -> new InetAddress[]{InetAddress.getByName("93.184.216.34")}
        );
        urlService = new UrlService(
                urlRepository,
                shortCodeGenerator,
                validator,
                urlCacheService,
                props,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void createsGeneratedShortUrlAndReturns201Payload() {
        UUID userId = UUID.randomUUID();
        when(shortCodeGenerator.nextCode()).thenReturn(new ShortCodeGenerator.GeneratedCode(101L, "AbC123"));
        when(urlRepository.save(any(UrlEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        Instant expiresAt = FIXED_NOW.plus(Duration.ofDays(7));
        CreateUrlResponse response = urlService.createShortUrl(
                new CreateUrlRequest("https://example.com/article", null, expiresAt),
                userId
        );

        assertThat(response.shortCode()).isEqualTo("AbC123");
        assertThat(response.shortUrl()).isEqualTo("https://sho.rt/AbC123");
        assertThat(response.expiresAt()).isEqualTo(expiresAt);

        ArgumentCaptor<UrlEntity> captor = ArgumentCaptor.forClass(UrlEntity.class);
        verify(urlRepository).save(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(userId);
        assertThat(captor.getValue().getId()).isEqualTo(101L);
    }

    @Test
    void rejectsDuplicateCustomAliasWithConflict() {
        when(shortCodeGenerator.nextCode()).thenReturn(new ShortCodeGenerator.GeneratedCode(102L, "XyZ987"));
        when(urlRepository.existsByShortCode("launch")).thenReturn(true);

        assertThatThrownBy(() -> urlService.createShortUrl(
                new CreateUrlRequest("https://example.com/launch", "launch", null),
                null
        ))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void redirectsActiveUrlAndThrows404Or410Otherwise() {
        UrlEntity active = new UrlEntity(1L, "live01", "https://example.com", null, FIXED_NOW, FIXED_NOW.plusSeconds(3600), true);
        UrlEntity expired = new UrlEntity(2L, "old001", "https://example.com", null, FIXED_NOW.minusSeconds(100), FIXED_NOW, true);
        UrlEntity deleted = new UrlEntity(3L, "del001", "https://example.com", null, FIXED_NOW.minusSeconds(100), null, false);

        when(urlCacheService.get(any())).thenReturn(new UrlCacheService.CacheLookup.Miss());
        when(urlRepository.findByShortCode("live01")).thenReturn(Optional.of(active));
        when(urlRepository.findByShortCode("old001")).thenReturn(Optional.of(expired));
        when(urlRepository.findByShortCode("del001")).thenReturn(Optional.of(deleted));
        when(urlRepository.findByShortCode("miss01")).thenReturn(Optional.empty());

        assertThat(urlService.resolveRedirectTarget("live01")).isEqualTo("https://example.com");

        assertThatThrownBy(() -> urlService.resolveRedirectTarget("miss01"))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.NOT_FOUND);

        assertThatThrownBy(() -> urlService.resolveRedirectTarget("old001"))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.GONE);

        assertThatThrownBy(() -> urlService.resolveRedirectTarget("del001"))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.GONE);
    }
}
