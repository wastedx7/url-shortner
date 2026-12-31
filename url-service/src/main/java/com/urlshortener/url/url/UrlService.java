package com.urlshortener.url.url;

import com.urlshortener.url.cache.UrlCacheService;
import com.urlshortener.url.common.ApiException;
import com.urlshortener.url.common.ShortUrlProperties;
import com.urlshortener.url.shortcode.ShortCodeGenerator;
import com.urlshortener.url.url.dto.CreateUrlRequest;
import com.urlshortener.url.url.dto.CreateUrlResponse;
import com.urlshortener.url.url.dto.PagedResponse;
import com.urlshortener.url.url.dto.UrlSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class UrlService {

    private final UrlRepository urlRepository;
    private final ShortCodeGenerator shortCodeGenerator;
    private final UrlValidator urlValidator;
    private final UrlCacheService urlCacheService;
    private final String baseUrl;
    private final Clock clock;

    public UrlService(
            UrlRepository urlRepository,
            ShortCodeGenerator shortCodeGenerator,
            UrlValidator urlValidator,
            UrlCacheService urlCacheService,
            ShortUrlProperties properties,
            Clock clock
    ) {
        this.urlRepository = urlRepository;
        this.shortCodeGenerator = shortCodeGenerator;
        this.urlValidator = urlValidator;
        this.urlCacheService = urlCacheService;
        this.baseUrl = stripTrailingSlash(properties.baseUrl());
        this.clock = clock;
    }

    @Transactional
    public CreateUrlResponse createShortUrl(CreateUrlRequest request, UUID userId) {
        URI validatedUri = urlValidator.validateLongUrl(request.longUrl());
        String customAlias = urlValidator.validateCustomAlias(request.customAlias());
        Instant now = Instant.now(clock);

        if (request.expiresAt() != null && !request.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid Expiry", "expiresAt must be in the future");
        }

        ShortCodeGenerator.GeneratedCode generated = shortCodeGenerator.nextCode();
        String shortCode;
        if (customAlias != null) {
            if (urlRepository.existsByShortCode(customAlias)) {
                throw new ApiException(HttpStatus.CONFLICT, "Alias Already Taken", "Custom alias is already in use: " + customAlias);
            }
            shortCode = customAlias;
        } else {
            shortCode = generated.shortCode();
        }

        UrlEntity entity = new UrlEntity(
                generated.id(),
                shortCode,
                validatedUri.toString(),
                userId,
                now,
                request.expiresAt(),
                true
        );
        urlRepository.save(entity);
        urlCacheService.evict(shortCode);

        return new CreateUrlResponse(shortCode, buildShortUrl(shortCode), entity.getExpiresAt());
    }

    @Transactional(readOnly = true)
    public String resolveRedirectTarget(String shortCode) {
        UrlCacheService.CacheLookup cached = urlCacheService.get(shortCode);
        if (cached instanceof UrlCacheService.CacheLookup.Hit hit) {
            return hit.longUrl();
        }
        if (cached instanceof UrlCacheService.CacheLookup.NegativeHit) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Short URL Not Found", "No URL found for code: " + shortCode);
        }
        if (cached instanceof UrlCacheService.CacheLookup.GoneHit) {
            throw new ApiException(HttpStatus.GONE, "Short URL Unavailable", "This short URL has expired or been deactivated");
        }

        UrlEntity entity = urlRepository.findByShortCode(shortCode).orElse(null);
        if (entity == null) {
            urlCacheService.putNegative(shortCode);
            throw new ApiException(HttpStatus.NOT_FOUND, "Short URL Not Found", "No URL found for code: " + shortCode);
        }

        Instant now = Instant.now(clock);
        if (!entity.isActive() || entity.isExpired(now)) {
            urlCacheService.putGone(shortCode);
            throw new ApiException(HttpStatus.GONE, "Short URL Unavailable", "This short URL has expired or been deactivated");
        }
        urlCacheService.putActive(shortCode, entity.getLongUrl(), entity.getExpiresAt());
        return entity.getLongUrl();
    }

    @Transactional(readOnly = true)
    public PagedResponse<UrlSummaryResponse> listUserUrls(UUID userId, int page, int size) {
        if (userId == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication Required", "Authentication is required to list URLs");
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Page<UrlEntity> result = urlRepository.findByUserIdAndActiveTrueOrderByCreatedAtDesc(
                userId,
                PageRequest.of(safePage, safeSize)
        );
        return new PagedResponse<>(
                result.getContent().stream().map(this::toSummary).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    @Transactional
    public void softDelete(String shortCode, UUID userId) {
        if (userId == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication Required", "Authentication is required to delete a URL");
        }
        UrlEntity entity = urlRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Short URL Not Found", "No URL found for code: " + shortCode));

        if (entity.getUserId() == null || !entity.getUserId().equals(userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Forbidden", "Only the owner can delete this short URL");
        }
        if (entity.isActive()) {
            entity.deactivate();
            urlRepository.save(entity);
            urlCacheService.evict(shortCode);
        }
    }

    private UrlSummaryResponse toSummary(UrlEntity entity) {
        return new UrlSummaryResponse(
                entity.getShortCode(),
                buildShortUrl(entity.getShortCode()),
                entity.getLongUrl(),
                entity.getCreatedAt(),
                entity.getExpiresAt(),
                entity.isActive()
        );
    }

    private String buildShortUrl(String shortCode) {
        return baseUrl + "/" + shortCode;
    }

    private static String stripTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
