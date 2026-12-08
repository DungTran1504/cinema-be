package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.web.ClientIp;
import com.cinema.common.web.IpRanges;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ClientIpTest {

    final IpRanges trusted = IpRanges.parse(IpRanges.PRIVATE);

    @Test
    void prefersCfConnectingIpFromTrustedProxy() {
        assertThat(ClientIp.from(Map.of("CF-Connecting-IP", "1.2.3.4", "X-Forwarded-For", "5.6.7.8")::get, "10.0.0.1", trusted))
                .isEqualTo("1.2.3.4");
    }

    @Test
    void ignoresHeadersFromUntrustedPeer() {
        assertThat(ClientIp.from(Map.of("CF-Connecting-IP", "1.2.3.4", "X-Forwarded-For", "5.6.7.8")::get, "203.0.113.5", trusted))
                .isEqualTo("203.0.113.5");
    }

    @Test
    void takesRightmostUntrustedForwardedHop() {
        assertThat(ClientIp.from(Map.of("X-Forwarded-For", "9.9.9.9, 2.2.2.2, 10.0.0.5")::get, "10.0.0.1", trusted)).isEqualTo("2.2.2.2");
    }

    @Test
    void allTrustedHopsGiveLeftmost() {
        assertThat(ClientIp.from(Map.of("X-Forwarded-For", "10.1.2.3, 10.0.0.5")::get, "127.0.0.1", trusted)).isEqualTo("10.1.2.3");
    }

    @Test
    void hostnameInHeaderIgnored() {
        assertThat(ClientIp.from(Map.of("CF-Connecting-IP", "evil.example")::get, "10.0.0.1", trusted)).isEqualTo("10.0.0.1");
    }

    @Test
    void fallsBackToRemoteAddress() {
        assertThat(ClientIp.from(Map.<String, String>of()::get, "10.0.0.1", trusted)).isEqualTo("10.0.0.1");
    }

    @Test
    void rangesMatchIpv4AndIpv6WithoutDns() {
        var r = IpRanges.parse(List.of("10.0.0.0/8", "::1/128"));
        assertThat(r.contains("10.9.8.7")).isTrue();
        assertThat(r.contains("11.0.0.1")).isFalse();
        assertThat(r.contains("::1")).isTrue();
        assertThat(r.contains("localhost")).isFalse();
    }
}
