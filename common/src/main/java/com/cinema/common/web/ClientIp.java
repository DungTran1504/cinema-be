package com.cinema.common.web;

import java.util.function.Function;

/** IP thật của khách. Chỉ tin header khi kết nối đến từ proxy tin cậy (Traefik/cloudflared trong mạng nội bộ). */
public final class ClientIp {

    private ClientIp() {
    }

    public static String from(Function<String, String> header, String remoteAddr, IpRanges trustedProxies) {
        if (!trustedProxies.contains(remoteAddr)) {
            return remoteAddr;
        }
        String cf = header.apply("CF-Connecting-IP");
        if (cf != null && IpRanges.isIpLiteral(cf.trim())) {
            return cf.trim();
        }
        String xff = header.apply("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] hops = xff.split(",");
            String leftmost = null;
            for (int i = hops.length - 1; i >= 0; i--) {
                String hop = hops[i].trim();
                if (!IpRanges.isIpLiteral(hop)) {
                    continue;
                }
                if (!trustedProxies.contains(hop)) {
                    return hop;
                }
                leftmost = hop;
            }
            if (leftmost != null) {
                return leftmost;
            }
        }
        return remoteAddr;
    }
}
