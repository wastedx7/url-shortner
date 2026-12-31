package com.urlshortener.url.url;

import com.urlshortener.url.common.ApiException;
import com.urlshortener.url.common.ShortUrlProperties;
import com.urlshortener.url.shortcode.ReservedWords;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class UrlValidator {

    private static final Pattern ALIAS_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{3,30}$");

    private final int maxUrlLength;
    private final String shortDomainHost;
    private final Set<String> blockedDomains;
    private final boolean resolveDns;
    private final ReservedWords reservedWords;
    private final HostResolver hostResolver;

    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolveAll(String host) throws UnknownHostException;
    }

    public UrlValidator(ShortUrlProperties properties, ReservedWords reservedWords) {
        this(properties, reservedWords, InetAddress::getAllByName);
    }

    public UrlValidator(ShortUrlProperties properties, ReservedWords reservedWords, HostResolver hostResolver) {
        this.maxUrlLength = properties.maxUrlLength();
        this.shortDomainHost = extractHost(properties.baseUrl());
        this.blockedDomains = (properties.blockedDomains() == null ? Set.<String>of() : properties.blockedDomains().stream()
                .map(d -> d.toLowerCase(Locale.ROOT).trim())
                .filter(d -> !d.isEmpty())
                .collect(Collectors.toUnmodifiableSet()));
        this.resolveDns = properties.resolveDnsForSsrf();
        this.reservedWords = reservedWords;
        this.hostResolver = hostResolver;
    }

    public URI validateLongUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw badRequest("longUrl must not be blank");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > maxUrlLength) {
            throw badRequest("longUrl exceeds maximum length of " + maxUrlLength + " characters");
        }

        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw badRequest("longUrl is not a valid URI");
        }

        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw badRequest("Only http and https URLs are allowed");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw badRequest("longUrl must include a valid host");
        }

        String normalizedHost = normalizeHost(host);

        if (shortDomainHost != null && normalizedHost.equals(shortDomainHost)) {
            throw badRequest("URL must not point to the shortener's own domain");
        }

        if (isBlockedDomain(normalizedHost)) {
            throw badRequest("Destination domain is blocked");
        }

        if (isLocalHostname(normalizedHost)) {
            throw badRequest("Private, loopback, or link-local hosts are not allowed");
        }

        if (isIpLiteral(normalizedHost)) {
            validateIpAddressLiteral(normalizedHost);
        } else if (resolveDns) {
            validateResolvedAddresses(normalizedHost);
        }

        return uri;
    }

    public String validateCustomAlias(String alias) {
        if (alias == null || alias.isBlank()) {
            return null;
        }
        String trimmed = alias.trim();
        if (!ALIAS_PATTERN.matcher(trimmed).matches()) {
            throw badRequest("customAlias must be 3-30 characters and contain only [A-Za-z0-9_-]");
        }
        if (reservedWords.isReserved(trimmed)) {
            throw badRequest("customAlias is a reserved word and cannot be used");
        }
        return trimmed;
    }

    private void validateIpAddressLiteral(String host) {
        try {
            InetAddress addr = InetAddress.getByName(host);
            if (isDisallowedAddress(addr)) {
                throw badRequest("Private, loopback, or link-local IP addresses are not allowed");
            }
        } catch (UnknownHostException e) {
            throw badRequest("Invalid IP address in URL host");
        }
    }

    private void validateResolvedAddresses(String host) {
        try {
            InetAddress[] addresses = hostResolver.resolveAll(host);
            for (InetAddress addr : addresses) {
                if (isDisallowedAddress(addr)) {
                    throw badRequest("Host resolves to a disallowed private, loopback, or link-local address");
                }
            }
        } catch (UnknownHostException e) {
            // Do not reject valid public domains purely due to transient/isolated DNS environments
        }
    }

    static boolean isDisallowedAddress(InetAddress addr) {
        if (addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = addr.getAddress();
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            // Carrier-grade NAT 100.64.0.0/10, 0.0.0.0/8, benchmark 198.18.0.0/15
            if (b0 == 0) {
                return true;
            }
            if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                return true;
            }
            if (b0 == 198 && (b1 == 18 || b1 == 19)) {
                return true;
            }
        } else if (bytes.length == 16) {
            // IPv6 Unique Local Address fc00::/7
            int b0 = bytes[0] & 0xFF;
            if ((b0 & 0xFE) == 0xFC) {
                return true;
            }
        }
        return false;
    }

    private boolean isBlockedDomain(String host) {
        for (String blocked : blockedDomains) {
            if (host.equals(blocked) || host.endsWith("." + blocked)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLocalHostname(String host) {
        return host.equals("localhost")
                || host.endsWith(".localhost")
                || host.endsWith(".local")
                || host.endsWith(".internal")
                || host.equals("metadata.google.internal");
    }

    private static boolean isIpLiteral(String host) {
        if (host.contains(":")) {
            return true;
        }
        boolean allDigitsAndDots = true;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (!Character.isDigit(c) && c != '.') {
                allDigitsAndDots = false;
                break;
            }
        }
        return allDigitsAndDots;
    }

    private static String normalizeHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.startsWith("[") && lower.endsWith("]")) {
            return lower.substring(1, lower.length() - 1);
        }
        return lower;
    }

    private static String extractHost(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return null;
        }
        try {
            String host = new URI(baseUrl).getHost();
            return host == null ? null : normalizeHost(host);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "Invalid URL Request", message);
    }
}
