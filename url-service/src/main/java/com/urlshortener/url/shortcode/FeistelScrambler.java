package com.urlshortener.url.shortcode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * Bijective 36-bit 6-round Feistel permutation keyed via HMAC-SHA256.
 * Domain: [0, 2^36 - 1] (68,719,476,736 unique values, mapping to 6-7 Base62 chars).
 */
public final class FeistelScrambler {

    public static final int DOMAIN_BITS = 36;
    private static final int HALF_BITS = DOMAIN_BITS / 2;
    private static final long HALF_MASK = (1L << HALF_BITS) - 1;
    public static final long MAX_VALUE = (1L << DOMAIN_BITS) - 1;
    private static final int ROUNDS = 6;
    private static final String HMAC_ALG = "HmacSHA256";

    private final byte[] keyBytes;

    public FeistelScrambler(String secretKey) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalArgumentException("Scramble key must not be blank");
        }
        this.keyBytes = secretKey.getBytes(StandardCharsets.UTF_8);
    }

    public long scramble(long id) {
        validateDomain(id);
        long left = (id >>> HALF_BITS) & HALF_MASK;
        long right = id & HALF_MASK;
        for (int round = 0; round < ROUNDS; round++) {
            long nextLeft = right;
            long nextRight = left ^ roundFunction(right, round);
            left = nextLeft;
            right = nextRight;
        }
        return (left << HALF_BITS) | right;
    }

    public long unscramble(long scrambled) {
        validateDomain(scrambled);
        long left = (scrambled >>> HALF_BITS) & HALF_MASK;
        long right = scrambled & HALF_MASK;
        for (int round = ROUNDS - 1; round >= 0; round--) {
            long prevRight = left;
            long prevLeft = right ^ roundFunction(left, round);
            left = prevLeft;
            right = prevRight;
        }
        return (left << HALF_BITS) | right;
    }

    private long roundFunction(long value, int round) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(keyBytes, HMAC_ALG));
            byte[] input = new byte[5];
            input[0] = (byte) round;
            input[1] = (byte) (value >>> 24);
            input[2] = (byte) (value >>> 16);
            input[3] = (byte) (value >>> 8);
            input[4] = (byte) value;
            byte[] digest = mac.doFinal(input);
            long combined = ((long) (digest[0] & 0xFF) << 24)
                    | ((long) (digest[1] & 0xFF) << 16)
                    | ((long) (digest[2] & 0xFF) << 8)
                    | (digest[3] & 0xFF);
            return combined & HALF_MASK;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to execute Feistel round function", e);
        }
    }

    private static void validateDomain(long value) {
        if (value < 0 || value > MAX_VALUE) {
            throw new IllegalArgumentException(
                    "ID out of 36-bit permutation domain [0, " + MAX_VALUE + "]: " + value
            );
        }
    }
}
