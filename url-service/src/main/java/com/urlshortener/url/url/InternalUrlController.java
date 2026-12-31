package com.urlshortener.url.url;

import com.urlshortener.url.url.dto.UrlOwnerResponse;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Hidden
@RestController
@RequestMapping("/internal/v1/urls")
public class InternalUrlController {

    private final UrlRepository urlRepository;

    public InternalUrlController(UrlRepository urlRepository) {
        this.urlRepository = urlRepository;
    }

    @GetMapping("/{shortCode}/owner")
    public UrlOwnerResponse getOwner(@PathVariable String shortCode) {
        return urlRepository.findByShortCode(shortCode)
                .map(entity -> new UrlOwnerResponse(entity.getShortCode(), entity.getUserId(), true))
                .orElseGet(() -> new UrlOwnerResponse(shortCode, null, false));
    }
}
