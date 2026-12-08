package com.cinema.booking.hold;

import com.cinema.booking.config.RedisGuard;
import com.cinema.common.web.IpRanges;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Giới hạn yêu cầu giữ ghế của khách theo IP và theo lượt giữ (cửa sổ 1 phút). Redis lỗi thì cho qua. */
@Component
public class HoldRateLimiter {

    public static final int PER_IP = 60;
    public static final int PER_HOLD = 30;

    private final StringRedisTemplate redis;
    private final IpRanges exempt;
    private final Clock clock;
    private final RedisGuard guard;

    @Autowired
    public HoldRateLimiter(StringRedisTemplate redis, @Value("${cinema.ratelimit.exempt-cidrs:}") List<String> exemptCidrs, Clock clock,
                           RedisGuard guard) {
        this.redis = redis;
        this.exempt = IpRanges.parse(exemptCidrs);
        this.clock = clock;
        this.guard = guard;
    }

    public boolean allow(String ip, UUID holdId) {
        if (isExempt(ip)) {
            return true;
        }
        return guard.call(() -> {
            long minute = clock.millis() / 60_000;
            if (incr("rl:ip:" + ip + ":" + minute) > PER_IP) {
                return false;
            }
            return holdId == null || incr("rl:hold:" + holdId + ":" + minute) <= PER_HOLD;
        }, true);
    }

    private long incr(String key) {
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1) {
            redis.expire(key, Duration.ofSeconds(90));
        }
        return n == null ? 0 : n;
    }

    private boolean isExempt(String ip) {
        return exempt.contains(ip);
    }
}
