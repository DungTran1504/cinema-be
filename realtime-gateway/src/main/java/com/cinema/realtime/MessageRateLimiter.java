package com.cinema.realtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Giới hạn số tin client gửi lên mỗi phiên trong một cửa sổ thời gian (mỗi subscribe kéo theo một lời gọi sang booking). */
public class MessageRateLimiter {

    private record Window(long start, int count) {
    }

    private final int max;
    private final long windowMillis;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public MessageRateLimiter(int max, long windowMillis) {
        this.max = max;
        this.windowMillis = windowMillis;
    }

    public boolean allow(String sessionId) {
        long now = System.currentTimeMillis();
        Window w = windows.compute(sessionId, (k, old) ->
                old == null || now - old.start() >= windowMillis ? new Window(now, 1) : new Window(old.start(), old.count() + 1));
        return w.count() <= max;
    }

    public void forget(String sessionId) {
        windows.remove(sessionId);
    }
}
