package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.time.CinemaTime;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CinemaTimeTest {

    @Test
    void lateNightUtcIsNextDayInVietnam() {
        assertThat(CinemaTime.businessDate(Instant.parse("2026-12-12T17:30:00Z"))).isEqualTo(LocalDate.of(2026, 12, 13));
    }

    @Test
    void startOfDayIsMidnightVietnam() {
        assertThat(CinemaTime.startOfDay(LocalDate.of(2026, 12, 13))).isEqualTo(Instant.parse("2026-12-12T17:00:00Z"));
    }
}
