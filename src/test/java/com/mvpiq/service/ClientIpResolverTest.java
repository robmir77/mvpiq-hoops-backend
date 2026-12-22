package com.mvpiq.service;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ClientIpResolverTest {
    private final ClientIpResolver resolver = new ClientIpResolver();

    @Test
    void selectsRightmostAddressAddedByTheTrustedIngress() {
        assertEquals("198.51.100.27", resolver.resolve(
                List.of("203.0.113.99, 198.51.100.27"), "10.0.0.4"));
    }

    @Test
    void ignoresInvalidForwardedValuesAndFallsBackToSocketAddress() {
        assertEquals("192.0.2.15", resolver.resolve(
                List.of("spoofed.example, 999.1.1.1"), "192.0.2.15"));
    }

    @Test
    void returnsUnknownRatherThanTrustingAHostname() {
        assertEquals("unknown", resolver.resolve(List.of("attacker.example"), "proxy.internal"));
    }

    @Test
    void supportsIpv6Addresses() {
        assertEquals("2001:db8::8", resolver.resolve(
                List.of("2001:db8::1, 2001:db8::8"), "127.0.0.1"));
    }
}