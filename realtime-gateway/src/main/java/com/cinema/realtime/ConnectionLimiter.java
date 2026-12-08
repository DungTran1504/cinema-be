package com.cinema.realtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Giới hạn số kết nối WebSocket đồng thời mỗi IP. */
public class ConnectionLimiter {

    private final int maxPerIp;
    private final Map<String, Integer> counts = new ConcurrentHashMap<>();

    public ConnectionLimiter(int maxPerIp) {
        this.maxPerIp = maxPerIp;
    }

    public boolean tryAcquire(String ip) {
        boolean[] ok = {false};
        counts.compute(ip, (k, n) -> {
            int current = n == null ? 0 : n;
            if (current >= maxPerIp) {
                return current;
            }
            ok[0] = true;
            return current + 1;
        });
        return ok[0];
    }

    public boolean isFull(String ip) {
        return counts.getOrDefault(ip, 0) >= maxPerIp;
    }

    public void release(String ip) {
        counts.computeIfPresent(ip, (k, n) -> n <= 1 ? null : n - 1);
    }
}
