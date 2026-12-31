package com.urlshortener.url.url;

import com.urlshortener.url.common.ApiException;
import com.urlshortener.url.url.dto.CreateUrlRequest;
import com.urlshortener.url.url.dto.CreateUrlResponse;
import com.urlshortener.url.url.dto.PagedResponse;
import com.urlshortener.url.url.dto.UrlSummaryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/urls")
@Tag(name = "URLs", description = "Short URL management endpoints")
public class UrlController {

    private static final String USER_ID_HEADER = "X-User-Id";

    private final UrlService urlService;

    public UrlController(UrlService urlService) {
        this.urlService = urlService;
    }

    @PostMapping
    @Operation(summary = "Create a short URL (anonymous or authenticated)")
    public ResponseEntity<CreateUrlResponse> createUrl(
            @Valid @RequestBody CreateUrlRequest request,
            @RequestHeader(value = USER_ID_HEADER, required = false) String userIdHeader
    ) {
        UUID userId = parseOptionalUserId(userIdHeader);
        CreateUrlResponse response = urlService.createShortUrl(request, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @Operation(summary = "List authenticated user's active short URLs", security = @SecurityRequirement(name = "bearerAuth"))
    public PagedResponse<UrlSummaryResponse> listUrls(
            @RequestHeader(value = USER_ID_HEADER, required = false) String userIdHeader,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        UUID userId = parseOptionalUserId(userIdHeader);
        return urlService.listUserUrls(userId, page, size);
    }

    @DeleteMapping("/{shortCode}")
    @Operation(summary = "Soft delete a short URL (owner only)", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<Void> deleteUrl(
            @PathVariable String shortCode,
            @RequestHeader(value = USER_ID_HEADER, required = false) String userIdHeader
    ) {
        UUID userId = parseOptionalUserId(userIdHeader);
        urlService.softDelete(shortCode, userId);
        return ResponseEntity.noContent().build();
    }

    private UUID parseOptionalUserId(String userIdHeader) {
        if (!StringUtils.hasText(userIdHeader)) {
            return null;
        }
        try {
            return UUID.fromString(userIdHeader.trim());
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid User Header", "X-User-Id header must be a valid UUID");
        }
    }
}
