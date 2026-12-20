package com.cinema.common.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ClocksTest {

    @Test
    void microsDropsNanosLikePostgres() {
        Clock base = Clock.fixed(Instant.parse("2030-01-01T00:00:00.123456789Z"), ZoneOffset.UTC);
        assertThat(Clocks.micros(base).instant()).isEqualTo(Instant.parse("2030-01-01T00:00:00.123456Z"));
    }

    @Test
    void microsMillisWorksOnJdk21() {
        // JDK 21: Clock.tick(<1 ms).millis() chia cho 0 ⇒ rate limiter lỗi, RedisGuard mở cầu dao, delta ghế bị bỏ.
        Clock base = Clock.fixed(Instant.parse("2030-01-01T00:00:00.123456789Z"), ZoneOffset.UTC);
        assertThat(Clocks.micros(base).millis()).isEqualTo(Instant.parse("2030-01-01T00:00:00.123Z").toEpochMilli());
    }
}
