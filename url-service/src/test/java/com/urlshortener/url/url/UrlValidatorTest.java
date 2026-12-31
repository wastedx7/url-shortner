package com.urlshortener.url.url;

import com.urlshortener.url.common.ApiException;
import com.urlshortener.url.common.ShortUrlProperties;
import com.urlshortener.url.shortcode.ReservedWords;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlValidatorTest {

    private UrlValidator validator;

    @BeforeEach
    void setUp() {
        ShortUrlProperties props = new ShortUrlProperties(
                "https://sho.rt",
                new ShortUrlProperties.IdRangeProperties("url_short_code", 10_000),
                "test-scramble-key",
                6,
                2048,
                List.of("evil.example", "blocked.test"),
                true,
                List.of("api", "admin", "health", "swagger-ui", "actuator")
        );
        ReservedWords reservedWords = new ReservedWords(props);
        validator = new UrlValidator(props, reservedWords, host -> {
            if (host.equals("rebind.example")) {
                return new InetAddress[]{InetAddress.getByName("10.0.0.5")};
            }
            if (host.equals("metadata-alias.example")) {
                return new InetAddress[]{InetAddress.getByName("169.254.169.254")};
            }
            return new InetAddress[]{InetAddress.getByName("93.184.216.34")};
        });
    }

    @Test
    void acceptsValidHttpAndHttpsUrls() {
        URI https = validator.validateLongUrl("https://example.com/path?a=1#frag");
        URI http = validator.validateLongUrl("http://example.org/docs");
        assertThat(https.getHost()).isEqualTo("example.com");
        assertThat(http.getScheme()).isEqualTo("http");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ftp://example.com/file",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "data:text/html,<h1>hi</h1>",
            "http://localhost/admin",
            "http://LOCALHOST:8080/internal",
            "http://sub.localhost/test",
            "http://service.internal/secret",
            "http://metadata.google.internal/computeMetadata/v1/",
            "http://127.0.0.1/admin",
            "http://127.0.0.2:8080",
            "http://0.0.0.0/",
            "http://10.0.0.1/private",
            "http://172.16.0.1/private",
            "http://192.168.1.10/router",
            "http://169.254.169.254/latest/meta-data/",
            "http://100.64.0.1/cgnat",
            "http://[::1]/loopback",
            "http://[fc00::1]/ula",
            "http://[fe80::1]/link-local",
            "https://sho.rt/abc123",
            "https://evil.example/phish",
            "https://sub.blocked.test/path",
            "https://rebind.example/ssrf",
            "https://metadata-alias.example/ssrf"
    })
    void rejectsInvalidOrUnsafeUrls(String url) {
        assertThatThrownBy(() -> validator.validateLongUrl(url))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsUrlExceedingMaxLength() {
        String tooLong = "https://example.com/" + "a".repeat(2040);
        assertThatThrownBy(() -> validator.validateLongUrl(tooLong))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("2048");
    }

    @Test
    void validatesCustomAliasesAndReservedWords() {
        assertThat(validator.validateCustomAlias(null)).isNull();
        assertThat(validator.validateCustomAlias("my_Link-01")).isEqualTo("my_Link-01");

        assertThatThrownBy(() -> validator.validateCustomAlias("ab"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validateCustomAlias("a".repeat(31)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validateCustomAlias("bad alias!"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validateCustomAlias("ADMIN"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("reserved");
        assertThatThrownBy(() -> validator.validateCustomAlias("swagger-ui"))
                .isInstanceOf(ApiException.class);
    }
}
