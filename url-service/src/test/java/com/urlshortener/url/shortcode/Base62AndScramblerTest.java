package com.urlshortener.url.shortcode;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Base62AndScramblerTest {

    @Test
    void base62RoundTripsValuesWithMinimumLength() {
        long[] values = {0L, 1L, 61L, 62L, 123456L, 56_800_235_583L, FeistelScrambler.MAX_VALUE};
        for (long value : values) {
            String encoded = Base62Encoder.encode(value, 6);
            assertThat(encoded.length()).isGreaterThanOrEqualTo(6);
            assertThat(encoded).matches("^[0-9a-zA-Z]+$");
            assertThat(Base62Encoder.decode(encoded)).isEqualTo(value);
        }
    }

    @Test
    void base62RejectsInvalidInputs() {
        assertThatThrownBy(() -> Base62Encoder.encode(-1, 6))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Base62Encoder.decode(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Base62Encoder.decode("abc-def"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void feistelScramblerIsBijectiveAndRoundTrips() {
        FeistelScrambler scrambler = new FeistelScrambler("unit-test-secret-key-for-feistel-12345");
        Set<Long> seen = new HashSet<>();

        for (long i = 0; i < 10_000; i++) {
            long scrambled = scrambler.scramble(i);
            assertThat(scrambled).isBetween(0L, FeistelScrambler.MAX_VALUE);
            assertThat(seen.add(scrambled)).as("duplicate scrambled output for input %d", i).isTrue();
            assertThat(scrambler.unscramble(scrambled)).isEqualTo(i);
        }

        long maxScrambled = scrambler.scramble(FeistelScrambler.MAX_VALUE);
        assertThat(scrambler.unscramble(maxScrambled)).isEqualTo(FeistelScrambler.MAX_VALUE);
    }

    @Test
    void feistelOutputsAreNonSequentialAndKeyDependent() {
        FeistelScrambler first = new FeistelScrambler("key-alpha-123456");
        FeistelScrambler second = new FeistelScrambler("key-beta-123456");

        long s1 = first.scramble(1L);
        long s2 = first.scramble(2L);
        long s3 = first.scramble(3L);

        assertThat(Math.abs(s2 - s1)).isGreaterThan(1000L);
        assertThat(Math.abs(s3 - s2)).isGreaterThan(1000L);
        assertThat(first.scramble(42L)).isNotEqualTo(second.scramble(42L));
    }

    @Test
    void feistelRejectsOutOfDomainValues() {
        FeistelScrambler scrambler = new FeistelScrambler("secret-key");
        assertThatThrownBy(() -> scrambler.scramble(-1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scrambler.scramble(FeistelScrambler.MAX_VALUE + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
