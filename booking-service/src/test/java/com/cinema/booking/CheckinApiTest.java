package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class CheckinApiTest extends BookingTestBase {

    @Test
    void validThenAlreadyUsed() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        assertThat(checkin(t, o.text("qr"), null).text("result")).isEqualTo("VALID");
        var again = checkin(t, o.text("qr"), null);
        assertThat(again.text("result")).isEqualTo("ALREADY_USED");
        assertThat(again.text("usedAt")).isNotBlank();
    }

    @Test
    void orderQrChecksInAllSeats() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var r = checkin(t, o.text("qr"), null);
        assertThat(r.body().path("seatLabels").size()).isEqualTo(2);
        assertThat(r.text("roomName")).isEqualTo("Phòng 1");
    }

    @Test
    void ticketQrChecksInOneSeat() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        String ticketQr = o.body().path("tickets").get(0).path("qr").asString();
        assertThat(checkin(t, ticketQr, null).body().path("seatLabels").size()).isEqualTo(1);
        assertThat(checkin(t, o.text("qr"), null).body().path("seatLabels").size()).isEqualTo(1);
    }

    @Test
    void wrongShowtimeReported() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var other = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        assertThat(checkin(t, o.text("qr"), other.showtimeId()).text("result")).isEqualTo("WRONG_SHOWTIME");
    }

    @Test
    void otherTenantTicketReported() {
        var a = tenant();
        var b = tenant();
        var st = openShowtime(a, 5);
        var o = paidOnlineOrder(a, st, st.seat(1));
        assertThat(checkin(b, o.text("qr"), null).text("result")).isEqualTo("WRONG_TENANT");
    }

    @Test
    void garbageQrIsInvalid() {
        var t = tenant();
        assertThat(checkin(t, "xin-chao", null).text("result")).isEqualTo("INVALID");
    }

    @Test
    void voidTicketReported() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        OwnerSql.update("update ticket set status = 'VOID' where order_id = ?", UUID.fromString(o.text("id")));
        assertThat(checkin(t, o.text("qr"), null).text("result")).isEqualTo("VOID");
    }

    @Test
    void concurrentScansAtTwoDoorsOnlyOneValid() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        Queue<String> results = new ConcurrentLinkedQueue<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 2; i++) {
                pool.submit(() -> results.add(checkin(t, o.text("qr"), null).text("result")));
            }
            pool.shutdown();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(results).containsExactlyInAnyOrder("VALID", "ALREADY_USED");
    }

    @Test
    void statsCountCheckedInAgainstSold() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        paidOnlineOrder(t, st, st.seat(3));
        checkin(t, o.text("qr"), null);
        var s = http.get("/api/v1/booking/checkin/stats?showtimeId=" + st.showtimeId(),
                com.cinema.testsupport.TestHttp.bearer(staffJwt(t, "TICKET_CHECKER")));
        assertThat(s.body().path("checkedIn").asLong()).isEqualTo(2L);
        assertThat(s.body().path("sold").asLong()).isEqualTo(3L);
    }

    @Test
    void customerCannotCheckIn() {
        var t = tenant();
        var r = http.post("/api/v1/booking/checkin", java.util.Map.of("qr", "x"), t.header());
        assertThat(r.status()).isEqualTo(401);
        assertThat(List.of(401)).contains(r.status());
    }

    @Test
    void statsOfShowtimeInOtherCinemaForbidden() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var jwt = staffJwt(t, "TICKET_CHECKER", UUID.randomUUID());
        var r = get("/api/v1/booking/checkin/stats?showtimeId=" + st.showtimeId(), com.cinema.testsupport.TestHttp.bearer(jwt));
        assertThat(r.status()).isEqualTo(403);
    }
}
