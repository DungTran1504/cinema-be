package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.jobs.HoldExpiryJob;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.booking.support.RedisSubscriber;
import com.cinema.testsupport.OwnerSql;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnectionFactory;

class HoldExpiryJobTest extends BookingTestBase {

    @Autowired
    HoldExpiryJob holdExpiryJob;

    @Autowired
    RedisConnectionFactory redis;

    @Test
    void expiredHoldReleasedAndPublished() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 5);
        var h = holdOnline(t, st, st.seat(1));
        try (var sub = new RedisSubscriber(redis, "seat:" + st.showtimeId())) {
            clock.advance(11, ChronoUnit.MINUTES);
            holdExpiryJob.run();
            assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
            var msg = sub.next(5);
            assertThat(msg).isNotNull();
            assertThat(msg.path("changes").get(0).path("status").asString()).isEqualTo("AVAILABLE");
        }
        assertThat(OwnerSql.string("select status from hold where id = ?", java.util.UUID.fromString(h.text("holdId")))).isEqualTo("EXPIRED");
    }

    @Test
    void jobReleasesAcrossTenants() {
        var a = tenant();
        var b = tenant();
        var sa = openShowtime(a, 3);
        var sb = openShowtime(b, 3);
        holdOnline(a, sa, sa.seat(1));
        holdOnline(b, sb, sb.seat(1));
        clock.advance(11, ChronoUnit.MINUTES);
        holdExpiryJob.run();
        assertThat(OwnerSql.count("select count(*) from seat_inventory where status = 'HELD' and showtime_id in (?, ?)",
                sa.showtimeId(), sb.showtimeId())).isZero();
    }

    @Test
    void activeHoldUntouched() {
        var t = tenant();
        var st = openShowtime(t, 3);
        holdOnline(t, st, st.seat(1));
        clock.advance(5, ChronoUnit.MINUTES);
        holdExpiryJob.run();
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
    }

    @Autowired
    com.cinema.booking.jobs.JobsDb jobsDb;

    @Test
    void jobsConnectionCannotWrite() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jobsDb.jdbc().sql("update hold set status = status where id = ?")
                .param(java.util.UUID.randomUUID()).update()).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void expiredHoldWithoutSeatsIsExpired() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var h = holdOnline(t, st, st.seat(1));
        removeSeat(t, h, st.seat(1));
        clock.advance(11, ChronoUnit.MINUTES);
        holdExpiryJob.run();
        assertThat(OwnerSql.string("select status from hold where id = ?", java.util.UUID.fromString(h.text("holdId")))).isEqualTo("EXPIRED");
    }

    @Autowired
    io.micrometer.core.instrument.MeterRegistry meters;

    @Test
    void expiredSeatsAreCounted() {
        var t = tenant();
        var st = openShowtime(t, 5);
        holdOnline(t, st, st.seat(1), st.seat(2));
        double before = meters.counter("booking.holds.expired.seats").count();
        clock.advance(11, ChronoUnit.MINUTES);
        holdExpiryJob.run();
        assertThat(meters.counter("booking.holds.expired.seats").count() - before).isEqualTo(2.0);
    }
}
