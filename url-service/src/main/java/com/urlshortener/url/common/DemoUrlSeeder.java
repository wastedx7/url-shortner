package com.urlshortener.url.common;

import com.urlshortener.url.shortcode.ShortCodeGenerator;
import com.urlshortener.url.url.UrlEntity;
import com.urlshortener.url.url.UrlRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
@Profile("demo")
public class DemoUrlSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUrlSeeder.class);
    public static final UUID DEMO_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final UrlRepository urlRepository;
    private final ShortCodeGenerator shortCodeGenerator;
    private final Clock clock;

    public DemoUrlSeeder(UrlRepository urlRepository, ShortCodeGenerator shortCodeGenerator, Clock clock) {
        this.urlRepository = urlRepository;
        this.shortCodeGenerator = shortCodeGenerator;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        Instant now = Instant.now(clock);
        List<SeedEntry> seeds = List.of(
                new SeedEntry("spring", "https://spring.io"),
                new SeedEntry("boot-docs", "https://docs.spring.io/spring-boot/"),
                new SeedEntry("java-docs", "https://docs.oracle.com/en/java/javase/21/")
        );
        for (SeedEntry seed : seeds) {
            if (!urlRepository.existsByShortCode(seed.alias())) {
                long id = shortCodeGenerator.nextCode().id();
                urlRepository.save(new UrlEntity(id, seed.alias(), seed.longUrl(), DEMO_USER_ID, now, null, true));
                log.info("Seeded demo short URL '{}' -> {}", seed.alias(), seed.longUrl());
            }
        }
    }

    private record SeedEntry(String alias, String longUrl) {
    }
}
