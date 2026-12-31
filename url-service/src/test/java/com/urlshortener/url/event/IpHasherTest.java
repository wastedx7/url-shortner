package com.urlshortener.url.event;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IpHasherTest {

    @Test
    void hashesIpWithSaltDeterministicallyAndNeverReturnsRawIp() {
        IpHasher hasherA = new IpHasher("salt-one");
        IpHasher hasherB = new IpHasher("salt-two");

        String rawIp = "203.0.113.42";
        String h1 = hasherA.hash(rawIp);
        String h2 = hasherA.hash(rawIp);
        String hOtherSalt = hasherB.hash(rawIp);

        assertThat(h1).isEqualTo(h2);
        assertThat(h1).hasSize(64).doesNotContain(rawIp);
        assertThat(h1).isNotEqualTo(hOtherSalt);
    }
}
