package com.cinema.common.time;

import java.time.Clock;
import java.time.Duration;

/** Đồng hồ bước micro giây: khớp độ chính xác của timestamptz trong Postgres (Linux cho nano giây). */
public final class Clocks {

    private static final Duration MICRO = Duration.ofNanos(1_000);

    private Clocks() {
    }

    public static Clock micros() {
        return micros(Clock.systemUTC());
    }

    public static Clock micros(Clock base) {
        return Clock.tick(base, MICRO);
    }
}
