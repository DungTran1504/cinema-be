package com.cinema.core.auth;

import com.cinema.common.crypto.Hashes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Mật khẩu tạm cho tài khoản vừa tạo hoặc vừa cấp lại. */
@Component
public class TempPasswords {

    /** Bỏ 0 O 1 l I: người nhận phải gõ lại bằng tay. */
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final int LENGTH = 10;
    private static final Duration TTL = Duration.ofHours(48);

    private final Clock clock;

    public TempPasswords(Clock clock) {
        this.clock = clock;
    }

    public String next() {
        return Hashes.randomCode(ALPHABET, LENGTH);
    }

    /** Hạn của mật khẩu cấp lúc này. */
    public Instant expiry() {
        return clock.instant().plus(TTL);
    }
}
