package com.cinema.booking.config;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Cầu dao Redis: sau một lần lỗi, bỏ qua Redis 5 giây để đường giữ ghế không phải chờ timeout liên tục. */
@Component
public class RedisGuard {

    private static final Logger log = LoggerFactory.getLogger(RedisGuard.class);

    private final AtomicLong openUntil = new AtomicLong();
    private final long coolDownMillis;

    @Autowired
    public RedisGuard(@Value("${cinema.redis.cool-down-ms:5000}") long coolDownMillis) {
        this.coolDownMillis = coolDownMillis;
    }

    public RedisGuard() {
        this(5_000);
    }

    public boolean available() {
        return System.currentTimeMillis() >= openUntil.get();
    }

    public void failed() {
        trip();
    }

    /** true nếu lần lỗi này mới mở cầu dao (trước đó đang đóng). */
    private boolean trip() {
        long now = System.currentTimeMillis();
        return openUntil.getAndSet(now + coolDownMillis) <= now;
    }

    public <T> T call(Supplier<T> op, T fallback) {
        if (!available()) {
            return fallback;
        }
        try {
            return op.get();
        } catch (RuntimeException e) {
            // Chỉ log lúc mở cầu dao: Redis sập lâu cũng chỉ 1 dòng mỗi cool-down.
            if (trip()) {
                log.warn("Lỗi khi gọi Redis, bỏ qua Redis {} ms: {}", coolDownMillis, e.toString());
            }
            return fallback;
        }
    }
}
