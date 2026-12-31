package com.urlshortener.url.url;

import com.urlshortener.url.event.ClickEventPublisher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@Tag(name = "Redirect", description = "Short URL redirect resolution")
public class RedirectController {

    private final UrlService urlService;
    private final ClickEventPublisher clickEventPublisher;

    public RedirectController(UrlService urlService, ClickEventPublisher clickEventPublisher) {
        this.urlService = urlService;
        this.clickEventPublisher = clickEventPublisher;
    }

    @GetMapping("/{shortCode:[A-Za-z0-9_-]{3,30}}")
    @Operation(summary = "Redirect a short code to its original URL")
    public ResponseEntity<Void> redirect(@PathVariable String shortCode, HttpServletRequest request) {
        String longUrl = urlService.resolveRedirectTarget(shortCode);
        String clientIp = extractClientIp(request);
        String userAgent = request.getHeader(HttpHeaders.USER_AGENT);
        String referrer = request.getHeader(HttpHeaders.REFERER);
        clickEventPublisher.publishAsync(shortCode, clientIp, userAgent, referrer);

        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, URI.create(longUrl).toString())
                .build();
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
