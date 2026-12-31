package com.urlshortener.analytics.stats;

import com.urlshortener.analytics.common.ApiException;
import com.urlshortener.analytics.common.CorrelationIdFilter;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

@Component
public class OwnershipClient {

    public record OwnershipResponse(String shortCode, UUID userId, boolean exists) {
    }

    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;

    public OwnershipClient(
            @Value("${analytics.url-service.base-url:http://localhost:8082}") String urlServiceBaseUrl,
            CircuitBreakerRegistry circuitBreakerRegistry
    ) {
        this.restClient = RestClient.builder()
                .baseUrl(urlServiceBaseUrl)
                .build();
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("urlServiceOwner", CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50f)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .build());
    }

    public OwnershipResponse fetchOwner(String shortCode) {
        String requestId = MDC.get(CorrelationIdFilter.MDC_KEY);
        try {
            return circuitBreaker.executeSupplier(() -> restClient.get()
                    .uri("/internal/v1/urls/{shortCode}/owner", shortCode)
                    .headers(headers -> {
                        if (requestId != null) {
                            headers.set(CorrelationIdFilter.HEADER_NAME, requestId);
                        }
                    })
                    .retrieve()
                    .body(OwnershipResponse.class));
        } catch (Exception e) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Ownership Verification Unavailable",
                    "Could not verify URL ownership right now; please retry"
            );
        }
    }
}
