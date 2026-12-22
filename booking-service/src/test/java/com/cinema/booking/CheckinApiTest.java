package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import java.util.List;
import java.util.Queue;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.util.Map;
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

    private TestResponse scan(TenantRef t, Map<String, Object> body) {
        return http.post("/api/v1/booking/checkin", body, TestHttp.bearer(staffJwt(t, "TICKET_CHECKER")));
    }

    private static void makeCouple(Opened st, int seat) {
        OwnerSql.update("update seat_inventory set seat_type = 'COUPLE' where showtime_id = ? and seat_id = ?", st.showtimeId(), st.seat(seat));
    }

    private static String ticketStatus(TestResponse order) {
        return OwnerSql.string("select status from ticket where order_id = ?", UUID.fromString(order.text("id")));
    }

    @Test
    void orderCodeChecksInWholeOrder() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        String typed = " " + o.text("code").toLowerCase() + " ";
        var r = scan(t, Map.of("code", typed));
        assertThat(r.text("result")).isEqualTo("VALID");
        assertThat(r.body().path("seatLabels").size()).isEqualTo(2);
        var again = scan(t, Map.of("code", typed));
        assertThat(again.text("result")).isEqualTo("ALREADY_USED");
        assertThat(again.text("usedAt")).isNotBlank();
    }

    @Test
    void ticketCodeChecksInOneSeat() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var second = o.body().path("tickets").get(1);
        assertThat(second.path("code").asString()).isEqualTo(o.text("code") + "-2");
        var r = scan(t, Map.of("code", second.path("code").asString()));
        assertThat(r.text("result")).isEqualTo("VALID");
        assertThat(r.body().path("seatLabels").size()).isEqualTo(1);
        assertThat(r.body().path("seatLabels").get(0).asString()).isEqualTo(second.path("seatLabel").asString());
    }

    @Test
    void unknownCodesAreInvalid() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var paid = paidOnlineOrder(t, st, st.seat(1));
        var unpaid = createOrder(t, holdOnline(t, st, st.seat(2)));
        var other = tenant();
        var otherShow = openShowtime(other, 5);
        var foreign = paidOnlineOrder(other, otherShow, otherShow.seat(1));
        for (String code : List.of("ABCD", "ZZZZZZZZ", paid.text("code") + "-9", paid.text("code") + "-0", unpaid.text("code"),
                foreign.text("code"))) {
            var r = scan(t, Map.of("code", code));
            assertThat(r.status()).as(code).isEqualTo(200);
            assertThat(r.text("result")).as(code).isEqualTo("INVALID");
        }
        assertThat(ticketStatus(paid)).isEqualTo("VALID");
        assertThat(ticketStatus(foreign)).isEqualTo("VALID");
    }

    @Test
    void typedTicketCodeToleratesDash() {
        var t = tenant();
        for (String dash : List.of("", " ", "–", "—", " - ")) {
            var st = openShowtime(t, 2);
            var o = paidOnlineOrder(t, st, st.seat(1));
            var r = scan(t, Map.of("code", o.text("code") + dash + "1"));
            assertThat(r.text("result")).as("gạch [%s]", dash).isEqualTo("VALID");
        }
    }

    /** Thứ tự nhãn theo DB (A1, A10, A2) khác thứ tự giữ: mã in và mã soát phải ra cùng ghế. */
    @Test
    void everyPrintedCodeOpensItsOwnSeat() {
        var t = tenant();
        var st = openShowtime(t, 12);
        var o = paidOnlineOrder(t, st, st.seat(2), st.seat(10), st.seat(1));
        assertThat(o.body().path("tickets").size()).isEqualTo(3);
        for (var ticket : o.body().path("tickets")) {
            var r = scan(t, Map.of("code", ticket.path("code").asString()));
            assertThat(r.text("result")).isEqualTo("VALID");
            assertThat(r.body().path("seatLabels").get(0).asString()).isEqualTo(ticket.path("seatLabel").asString());
        }
    }

    @Test
    void otherCinemaCheckerNeverUsesTicket() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var jwt = TestHttp.bearer(staffJwt(t, "TICKET_CHECKER", UUID.randomUUID()));
        for (var body : List.of(Map.of("qr", o.text("qr")), Map.of("code", o.text("code")))) {
            assertThat(http.post("/api/v1/booking/checkin", body, jwt).text("result")).isEqualTo("WRONG_SHOWTIME");
            assertThat(ticketStatus(o)).isEqualTo("VALID");
        }
    }

    @Test
    void showtimeListRejectsOtherDays() {
        var t = tenant();
        var a = openShowtime(t, 5);
        var b = openShowtime(t, 5);
        var o = paidOnlineOrder(t, b, b.seat(1));
        var wrong = scan(t, Map.of("qr", o.text("qr"), "showtimeIds", List.of(a.showtimeId())));
        assertThat(wrong.text("result")).isEqualTo("WRONG_SHOWTIME");
        assertThat(scan(t, Map.of("code", o.text("code"), "showtimeIds", List.of())).text("result")).isEqualTo("WRONG_SHOWTIME");
        assertThat(ticketStatus(o)).isEqualTo("VALID");
        var ok = scan(t, Map.of("qr", o.text("qr"), "showtimeIds", List.of(a.showtimeId(), b.showtimeId())));
        assertThat(ok.text("result")).isEqualTo("VALID");
    }

    @Test
    void resultCarriesMovieOrderAndGuests() {
        var t = tenant();
        var st = openShowtime(t, 5);
        makeCouple(st, 1);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var r = scan(t, Map.of("qr", o.text("qr")));
        assertThat(r.text("result")).isEqualTo("VALID");
        assertThat(r.text("movieTitle")).isEqualTo("Hành Tinh Cuối Cùng");
        assertThat(r.text("cinemaName")).isEqualTo("Cụm 1");
        assertThat(r.text("cinemaId")).isEqualTo(st.cinemaId().toString());
        assertThat(r.text("orderCode")).isEqualTo(o.text("code"));
        assertThat(r.body().path("guests").asInt()).isEqualTo(3);
    }

    @Test
    void statsSumShowtimesAndGuests() {
        var t = tenant();
        var a = openShowtime(t, 5);
        var b = openShowtime(t, 5);
        makeCouple(a, 1);
        var o = paidOnlineOrder(t, a, a.seat(1), a.seat(2));
        paidOnlineOrder(t, b, b.seat(1));
        assertThat(checkin(t, o.text("qr"), null).text("result")).isEqualTo("VALID");
        String path = "/api/v1/booking/checkin/stats?showtimeId=" + a.showtimeId() + "," + b.showtimeId();
        var s = get(path, TestHttp.bearer(staffJwt(t, "TICKET_CHECKER")));
        assertThat(s.status()).isEqualTo(200);
        assertThat(s.body().path("checkedIn").asLong()).isEqualTo(2L);
        assertThat(s.body().path("sold").asLong()).isEqualTo(3L);
        assertThat(s.body().path("guestsIn").asLong()).isEqualTo(3L);
        assertThat(s.body().path("guests").asLong()).isEqualTo(4L);
        assertThat(get(path + "," + UUID.randomUUID(), TestHttp.bearer(staffJwt(t, "TICKET_CHECKER"))).status()).isEqualTo(404);
        // Một suất trong danh sách thuộc cụm khác ⇒ từ chối cả yêu cầu.
        assertThat(get(path, TestHttp.bearer(staffJwt(t, "TICKET_CHECKER", a.cinemaId()))).status()).isEqualTo(403);
    }
}
