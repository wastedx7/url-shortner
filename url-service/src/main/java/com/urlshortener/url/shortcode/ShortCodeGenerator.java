package com.urlshortener.url.shortcode;

public interface ShortCodeGenerator {

    record GeneratedCode(long id, String shortCode) {
    }

    GeneratedCode nextCode();
}
