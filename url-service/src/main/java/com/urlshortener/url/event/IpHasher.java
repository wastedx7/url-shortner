package com.urlshortener.url.event;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Component
public class IpHasher {

    private final byte[] saltBytes;

    public IpHasher(@Value("${url-shortener.ip-hash-salt:dev-only-change-me-ip-hash-salt}") String salt) {
        if (salt == null || salt.isBlank()) {
            throw new IllegalArgumentException("IP hash salt must not be blank");
        }
        this.saltBytes = salt.getBytes(StandardCharsets.UTF_8);
    }

    public String hash(String rawIp) {
        String normalized = (rawIp == null || rawIp.isBlank()) ? "unknown" : rawIp.trim();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(saltBytes);
            digest.update((byte) ':');
            byte[] hash = digest.digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
