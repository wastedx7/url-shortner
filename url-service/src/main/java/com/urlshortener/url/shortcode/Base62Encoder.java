package com.urlshortener.url.shortcode;

public final class Base62Encoder {

    private static final char[] ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray();
    private static final int BASE = ALPHABET.length;

    private Base62Encoder() {
    }

    public static String encode(long value, int minLength) {
        if (value < 0) {
            throw new IllegalArgumentException("Value must be non-negative: " + value);
        }
        StringBuilder sb = new StringBuilder();
        long current = value;
        do {
            int remainder = (int) (current % BASE);
            sb.append(ALPHABET[remainder]);
            current /= BASE;
        } while (current > 0);

        while (sb.length() < minLength) {
            sb.append('0');
        }
        return sb.reverse().toString();
    }

    public static long decode(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            throw new IllegalArgumentException("Encoded value must not be empty");
        }
        long result = 0;
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            int digit = charToDigit(c);
            if (digit < 0) {
                throw new IllegalArgumentException("Invalid Base62 character: " + c);
            }
            result = result * BASE + digit;
        }
        return result;
    }

    private static int charToDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'z') {
            return 10 + (c - 'a');
        }
        if (c >= 'A' && c <= 'Z') {
            return 36 + (c - 'A');
        }
        return -1;
    }
}
