package com.urlshortener.gateway.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.gateway.filter.CorrelationIdGlobalFilter;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@Order(-2)
public class GlobalErrorWebExceptionHandler implements ErrorWebExceptionHandler {

    private final ObjectMapper objectMapper;

    public GlobalErrorWebExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }

        HttpStatusCode statusCode = (ex instanceof ResponseStatusException rse)
                ? rse.getStatusCode()
                : HttpStatus.BAD_GATEWAY;
        String detail = (ex instanceof ResponseStatusException rse && rse.getReason() != null)
                ? rse.getReason()
                : "Upstream service is temporarily unavailable";
        String title = HttpStatus.resolve(statusCode.value()) != null
                ? HttpStatus.resolve(statusCode.value()).getReasonPhrase()
                : "Gateway Error";

        exchange.getResponse().setStatusCode(statusCode);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);

        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "https://url-shortener.local/errors/" + statusCode.value());
        problem.put("title", title);
        problem.put("status", statusCode.value());
        problem.put("detail", detail);
        problem.put("instance", exchange.getRequest().getURI().getPath());
        problem.put("timestamp", Instant.now().toString());
        String requestId = exchange.getResponse().getHeaders().getFirst(CorrelationIdGlobalFilter.HEADER_NAME);
        if (requestId != null) {
            problem.put("requestId", requestId);
        }

        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(problem);
        } catch (Exception e) {
            bytes = ("{\"title\":\"" + title + "\",\"status\":" + statusCode.value() + "}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
