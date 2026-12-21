package com.cinema.booking.ticket;

import com.cinema.booking.config.RedisGuard;
import com.cinema.common.web.IpRanges;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Giới hạn tra cứu vé theo IP (cửa sổ 1 phút). Redis lỗi thì cho qua. */
@Component
public class LookupRateLimiter {

    public static final int PER_IP = 10;

    private final StringRedisTemplate redis;
    private final IpRanges exempt;
    private final Clock clock;
    private final RedisGuard guard;

    @Autowired
    public LookupRateLimiter(StringRedisTemplate redis, @Value("${cinema.ratelimit.exempt-cidrs:}") List<String> exemptCidrs, Clock clock,
                             RedisGuard guard) {
        this.redis = redis;
        this.exempt = IpRanges.parse(exemptCidrs);
        this.clock = clock;
        this.guard = guard;
    }

    public boolean allow(String ip) {
        if (exempt.contains(ip)) {
            return true;
        }
        return guard.call(() -> {
            String key = "rl:lookup:" + ip + ":" + clock.millis() / 60_000;
            Long n = redis.opsForValue().increment(key);
            if (n != null && n == 1) {
                redis.expire(key, Duration.ofSeconds(90));
            }
            return n == null || n <= PER_IP;
        }, true);
    }
}
