package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.List;

/**
 * Resolves the client address from Render's forwarded chain.
 * Render forwards the client chain in X-Forwarded-For. The rightmost valid
 * address is selected to avoid trusting a caller-controlled prefix; verify the
 * exact proxy chain in the deployed environment before relying on IP lockouts.
 */
@ApplicationScoped
public class ClientIpResolver {
    public String resolve(List<String> forwardedForHeaders, String socketAddress) {
        if (forwardedForHeaders != null) {
            for (int headerIndex = forwardedForHeaders.size() - 1; headerIndex >= 0; headerIndex--) {
                String header = forwardedForHeaders.get(headerIndex);
                if (header == null) continue;
                String[] addresses = header.split(",");
                for (int addressIndex = addresses.length - 1; addressIndex >= 0; addressIndex--) {
                    String candidate = normalize(addresses[addressIndex]);
                    if (isIpLiteral(candidate)) return candidate;
                }
            }
        }
        String fallback = normalize(socketAddress);
        return isIpLiteral(fallback) ? fallback : "unknown";
    }

    private String normalize(String value) {
        if (value == null) return "";
        String candidate = value.trim();
        if (candidate.startsWith("[") && candidate.endsWith("]")) {
            candidate = candidate.substring(1, candidate.length() - 1);
        }
        return candidate;
    }

    private boolean isIpLiteral(String value) {
        if (value.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) {
            String[] octets = value.split("\\.");
            for (String octet : octets) {
                try {
                    if (Integer.parseInt(octet) > 255) return false;
                } catch (NumberFormatException ex) {
                    return false;
                }
            }
            return true;
        }
        if (!value.contains(":") || !value.matches("[0-9a-fA-F:]+")) return false;
        try {
            return InetAddress.getByName(value) instanceof Inet6Address;
        } catch (Exception ex) {
            return false;
        }
    }
}