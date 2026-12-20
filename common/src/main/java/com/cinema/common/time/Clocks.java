package com.cinema.common.time;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/** Đồng hồ bước micro giây: khớp độ chính xác của timestamptz trong Postgres (Linux cho nano giây). */
public final class Clocks {

    private Clocks() {
    }

    public static Clock micros() {
        return micros(Clock.systemUTC());
    }

    public static Clock micros(Clock base) {
        return new MicrosClock(base);
    }

    // Không dùng Clock.tick(1 µs): trên JDK 21 millis() của nó chia cho 0.
    private static final class MicrosClock extends Clock {

        private final Clock base;

        MicrosClock(Clock base) {
            this.base = Objects.requireNonNull(base);
        }

        @Override
        public Instant instant() {
            return base.instant().truncatedTo(ChronoUnit.MICROS);
        }

        @Override
        public long millis() {
            return base.millis();
        }

        @Override
        public ZoneId getZone() {
            return base.getZone();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return zone.equals(base.getZone()) ? this : new MicrosClock(base.withZone(zone));
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof MicrosClock other && base.equals(other.base);
        }

        @Override
        public int hashCode() {
            return base.hashCode() ^ 1_000;
        }

        @Override
        public String toString() {
            return "MicrosClock[" + base + "]";
        }
    }
}
