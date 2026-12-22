package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestResponse;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SeatMapApiTest extends BookingTestBase {

    private static String seatStatus(TestResponse snapshot, UUID seat) {
        for (var n : snapshot.body().path("seats")) {
            if (n.path("seatId").asString().equals(seat.toString())) {
                return n.path("status").asString();
            }
        }
        return null;
    }

    @Test
    void snapshotListsSeatsWithVersion() {
        var t = tenant();
        var st = openShowtime(t, 6);
        var s = http.get("/api/v1/booking/showtimes/" + st.showtimeId() + "/seats", t.header());
        assertThat(s.status()).isEqualTo(200);
        assertThat(s.body().path("seats").size()).isEqualTo(6);
        assertThat(s.text("salesStatus")).isEqualTo("ON_SALE");
        assertThat(s.body().path("version").asLong()).isZero();
    }

    @Test
    void pendingPaymentShownAsHeldPublicly() {
        var t = tenant();
        var st = openShowtime(t, 6);
        OwnerSql.update("update seat_inventory set status = 'PENDING_PAYMENT' where showtime_id = ? and seat_id = ?", st.showtimeId(), st.seat(1));
        var s = http.get("/api/v1/booking/showtimes/" + st.showtimeId() + "/seats", t.header());
        assertThat(seatStatus(s, st.seat(1))).isEqualTo("HELD");
    }

    @Test
    void heldSeatAppearsAfterHold() {
        var t = tenant();
        var st = openShowtime(t, 6);
        http.get("/api/v1/booking/showtimes/" + st.showtimeId() + "/seats", t.header());
        holdOnline(t, st, st.seat(2));
        var s = http.get("/api/v1/booking/showtimes/" + st.showtimeId() + "/seats", t.header());
        assertThat(seatStatus(s, st.seat(2))).isEqualTo("HELD");
        assertThat(s.body().path("version").asLong()).isEqualTo(1L);
    }

    @Test
    void otherTenantCannotReadSeatMap() {
        var t = tenant();
        var st = openShowtime(t, 6);
        http.get("/api/v1/booking/showtimes/" + st.showtimeId() + "/seats", t.header());
        var other = tenant();
        assertThat(http.get("/api/v1/booking/showtimes/" + st.showtimeId() + "/seats", other.header()).status()).isEqualTo(404);
    }

    @Test
    void availabilityExcludesBlocked() {
        var t = tenant();
        var st = openShowtime(t, 20, 1, clock.instant().plusSeconds(86400));
        holdOnline(t, st, st.seat(1));
        var r = http.get("/api/v1/booking/showtimes/availability?ids=" + st.showtimeId(), t.header());
        assertThat(r.body().get(0).path("total").asLong()).isEqualTo(19L);
        assertThat(r.body().get(0).path("available").asLong()).isEqualTo(18L);
    }

    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

    @Test
    void snapshotOlderThanPublishedVersionIsNotCached() {
        var t = tenant();
        var st = openShowtime(t, 5);
        long v = com.cinema.testsupport.OwnerSql.count("select version from showtime_state where showtime_id = ?", st.showtimeId());
        // Giả lập: một thay đổi mới hơn đã phát trong lúc request này đang đọc DB.
        redisTemplate.opsForValue().set(com.cinema.booking.seatmap.SeatMapQuery.versionKey(st.showtimeId()), String.valueOf(v + 1));
        redisTemplate.delete(com.cinema.booking.seatmap.SeatMapQuery.cacheKey(st.showtimeId()));
        assertThat(get("/api/v1/booking/showtimes/" + st.showtimeId() + "/seats", t.header()).status()).isEqualTo(200);
        assertThat(redisTemplate.hasKey(com.cinema.booking.seatmap.SeatMapQuery.cacheKey(st.showtimeId()))).isFalse();
    }

    @Test
    void availabilitySplitsSoldAndHeld() {
        var t = tenant();
        var st = openShowtime(t, 20, 1, clock.instant().plusSeconds(86400));
        UUID cashier = UUID.randomUUID();
        var h = holdAsCashier(t, cashier, st, st.seat(1), st.seat(2));
        assertThat(counterOrder(t, cashier, h, "CASH").status()).isEqualTo(201);
        assertThat(holdOnline(t, st, st.seat(3), st.seat(4), st.seat(5)).status()).isEqualTo(201);
        assertAvailability(t, st, 2, 3, 14, 19);
        clock.advance(11, ChronoUnit.MINUTES);
        assertAvailability(t, st, 2, 0, 17, 19);
        // Ghế chờ thanh toán vẫn tính là đang giữ.
        OwnerSql.update("update seat_inventory set status = 'PENDING_PAYMENT' where showtime_id = ? and seat_id = ?", st.showtimeId(), st.seat(6));
        assertAvailability(t, st, 2, 1, 16, 19);
    }

    private void assertAvailability(TenantRef t, Opened st, long sold, long held, long available, long total) {
        var a = http.get("/api/v1/booking/showtimes/availability?ids=" + st.showtimeId(), t.header()).body().get(0);
        assertThat(java.util.List.of(a.path("sold").asLong(-1), a.path("held").asLong(-1), a.path("available").asLong(), a.path("total").asLong()))
                .as("sold, held, available, total").containsExactly(sold, held, available, total);
    }
}
