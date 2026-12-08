package com.cinema.booking.config;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Cầu dao Redis: sau một lần lỗi, bỏ qua Redis 5 giây để đường giữ ghế không phải chờ timeout liên tục. */
@Component
public class RedisGuard {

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
        openUntil.set(System.currentTimeMillis() + coolDownMillis);
    }

    public <T> T call(Supplier<T> op, T fallback) {
        if (!available()) {
            return fallback;
        }
        try {
            return op.get();
        } catch (RuntimeException e) {
            failed();
            return fallback;
        }
    }
}
