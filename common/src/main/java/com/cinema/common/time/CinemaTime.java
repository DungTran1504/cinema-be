package com.cinema.common.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class CinemaTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private CinemaTime() {
    }

    public static LocalDate businessDate(Instant instant) {
        return instant.atZone(ZONE).toLocalDate();
    }

    public static Instant startOfDay(LocalDate date) {
        return date.atStartOfDay(ZONE).toInstant();
    }
}
