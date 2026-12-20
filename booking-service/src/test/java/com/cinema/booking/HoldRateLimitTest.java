package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.hold.HoldRateLimiter;
import com.cinema.booking.config.RedisGuard;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.time.Clocks;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "cinema.ratelimit.exempt-cidrs=10.0.0.0/8")
class HoldRateLimitTest extends BookingTestBase {

    @Autowired
    StringRedisTemplate redis;

    @Test
    void sixtyFirstRequestFromSameIpIs429() {
        var t = tenant();
        var st = openShowtime(t, 4);
        String ip = "203.0.113." + (1 + (int) (Math.random() * 200));
        for (int i = 0; i < 60; i++) {
            assertThat(holdOnlineFromIp(t, st, ip, UUID.randomUUID()).status()).isNotEqualTo(429);
        }
        var r = holdOnlineFromIp(t, st, ip, UUID.randomUUID());
        assertThat(r.status()).isEqualTo(429);
        assertThat(r.code()).isEqualTo("RATE_LIMITED");
    }

    @Test
    void exemptCidrNotLimited() {
        var t = tenant();
        var st = openShowtime(t, 4);
        int last = 0;
        for (int i = 0; i < 80; i++) {
            last = holdOnlineFromIp(t, st, "10.1.2.3", UUID.randomUUID()).status();
        }
        assertThat(last).isNotEqualTo(429);
    }

    @Test
    void limitsWithAppClock() {
        // Đồng hồ thật của app (test khác dùng MutableClock nên không thấy lỗi millis() trên JDK 21).
        var limiter = new HoldRateLimiter(redis, List.of(), Clocks.micros(), new RedisGuard());
        String ip = "198.51.100." + (1 + (int) (Math.random() * 200));
        for (int i = 0; i < 60; i++) {
            assertThat(limiter.allow(ip, null)).isTrue();
        }
        assertThat(limiter.allow(ip, null)).isFalse();
    }

    @Test
    void redisDownDoesNotBlockHolds() {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", 1));
        factory.afterPropertiesSet();
        var limiter = new HoldRateLimiter(new StringRedisTemplate(factory), List.of(), Clock.systemUTC(), new com.cinema.booking.config.RedisGuard());
        assertThat(limiter.allow("203.0.113.9", null)).isTrue();
        factory.destroy();
    }
}
