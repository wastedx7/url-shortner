package com.urlshortener.url.shortcode;

import com.urlshortener.url.common.ShortUrlProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class ReservedWords {

    private final Set<String> words;

    public ReservedWords(ShortUrlProperties properties) {
        this.words = (properties.reservedWords() == null ? Set.<String>of() : properties.reservedWords().stream()
                .map(w -> w.toLowerCase(Locale.ROOT).trim())
                .collect(Collectors.toUnmodifiableSet()));
    }

    public boolean isReserved(String alias) {
        return alias != null && words.contains(alias.toLowerCase(Locale.ROOT));
    }
}
