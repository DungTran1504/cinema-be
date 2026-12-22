package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.cinema.booking.support.BookingTestBase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HoldApiTest extends BookingTestBase {

    TenantRef t;
    Opened st;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 20);
    }

    @Test
    void onlineHoldReturnsTokenAndExpiry() {
        var h = holdOnline(t, st, st.seat(1));
        assertThat(h.status()).isEqualTo(201);
        assertThat(h.text("holdToken")).isNotBlank();
        assertThat(Instant.parse(h.text("expiresAt"))).isCloseTo(clock.instant().plus(10, ChronoUnit.MINUTES), within(5, ChronoUnit.SECONDS));
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
    }

    @Test
    void onlineSalesPausedBlocksOnlineHoldsNotCounter() {
        var h = holdOnline(t, st, st.seat(1));
        assertThat(h.status()).isEqualTo(201);
        setOnlineSales(t, false);
        var blocked = holdOnline(t, st, st.seat(2));
        assertThat(blocked.status()).isEqualTo(409);
        assertThat(blocked.code()).isEqualTo("ONLINE_SALES_PAUSED");
        var add = addSeats(t, h, st.seat(3));
        assertThat(add.status()).isEqualTo(409);
        assertThat(add.code()).isEqualTo("ONLINE_SALES_PAUSED");
        assertThat(removeSeat(t, h, st.seat(1)).status()).isEqualTo(200);
        assertThat(holdAsCashier(t, UUID.randomUUID(), st, st.seat(3)).status()).isEqualTo(201);
    }

    @Test
    void secondCustomerGetsSeatUnavailable() {
        holdOnline(t, st, st.seat(1));
        var e = holdOnline(t, st, st.seat(1));
        assertThat(e.status()).isEqualTo(409);
        assertThat(e.code()).isEqualTo("SEAT_UNAVAILABLE");
        assertThat(e.body().path("details").path("seatIds").get(0).asString()).isEqualTo(st.seat(1).toString());
    }

    @Test
    void holdWithForeignSeatIsRejectedWithoutPartialHold() {
        var other = openShowtime(t, 5);
        var e = holdOnline(t, st, st.seat(1), other.seat(1));
        assertThat(e.code()).isEqualTo("SEAT_UNAVAILABLE");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
    }

    @Test
    void showtimeOfOtherTenantIsNotFound() {
        var other = tenant();
        var e = holdOnline(other, st, st.seat(1));
        assertThat(e.status()).isEqualTo(404);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
    }

    @Test
    void takenSeatOfOtherTenantShowtimeIsStillNotFound() {
        holdOnline(t, st, st.seat(1));
        var e = holdOnline(tenant(), st, st.seat(1));
        assertThat(e.status()).isEqualTo(404);
    }

    @Test
    void ninthSeatExceedsMax() {
        var h = holdOnline(t, st, st.seat(1), st.seat(2), st.seat(3), st.seat(4), st.seat(5), st.seat(6), st.seat(7), st.seat(8));
        assertThat(h.status()).isEqualTo(201);
        var e = addSeats(t, h, st.seat(9));
        assertThat(e.status()).isEqualTo(422);
        assertThat(e.code()).isEqualTo("MAX_SEATS_EXCEEDED");
    }

    @Test
    void addingSeatDoesNotExtendExpiry() {
        // Đồng hồ Linux có nano giây, Postgres chỉ lưu micro giây.
        clock.setInstant(clock.instant().plusNanos(789));
        var h = holdOnline(t, st, st.seat(1));
        clock.advance(3, ChronoUnit.MINUTES);
        var a = addSeats(t, h, st.seat(2));
        assertThat(a.status()).isEqualTo(200);
        assertThat(a.text("expiresAt")).isEqualTo(h.text("expiresAt"));
        assertThat(a.body().path("seatIds").size()).isEqualTo(2);
    }

    @Test
    void removeSeatFreesIt() {
        var h = holdOnline(t, st, st.seat(1), st.seat(2));
        var r = removeSeat(t, h, st.seat(1));
        assertThat(r.body().path("seatIds").size()).isEqualTo(1);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
    }

    @Test
    void expiredHoldSeatCanBeTakenByOthers() {
        holdOnline(t, st, st.seat(1));
        clock.advance(11, ChronoUnit.MINUTES);
        var h2 = holdOnline(t, st, st.seat(1));
        assertThat(h2.status()).isEqualTo(201);
    }

    @Test
    void expiredHoldCannotAddSeats() {
        var h = holdOnline(t, st, st.seat(1));
        clock.advance(11, ChronoUnit.MINUTES);
        assertThat(addSeats(t, h, st.seat(2)).code()).isEqualTo("HOLD_EXPIRED");
    }

    @Test
    void wrongTokenIsForbidden() {
        var h = holdOnline(t, st, st.seat(1));
        assertThat(addSeatsWithToken(t, h.text("holdId"), "x", st.seat(2)).code()).isEqualTo("HOLD_FORBIDDEN");
    }

    @Test
    void onlineCannotTakeSeatHeldByCounter() {
        holdAsCashier(t, UUID.randomUUID(), st, st.seat(1));
        assertThat(holdOnline(t, st, st.seat(1)).code()).isEqualTo("SEAT_UNAVAILABLE");
        assertThat(com.cinema.testsupport.OwnerSql.string("select held_by from seat_inventory where showtime_id = ? and seat_id = ?",
                st.showtimeId(), st.seat(1))).isEqualTo("COUNTER");
    }

    @Test
    void closedSalesRejected() {
        var past = openShowtime(t, 5, 0, clock.instant().minus(20, ChronoUnit.MINUTES));
        assertThat(holdOnline(t, past, past.seat(1)).code()).isEqualTo("SALES_CLOSED");
    }

    @Test
    void holdWithoutTenantHeaderRejected() {
        var r = http.post("/api/v1/booking/holds", java.util.Map.of("showtimeId", st.showtimeId(), "seatIds", java.util.List.of(st.seat(1))),
                java.util.Map.of());
        assertThat(r.status()).isEqualTo(403);
    }

    @Test
    void getHoldReturnsLatestOrderId() {
        var h = holdOnline(t, st, st.seat(1), st.seat(2));
        String path = "/api/v1/booking/holds/" + h.text("holdId");
        var hdr = java.util.Map.of("X-Tenant", t.slug(), "X-Hold-Token", h.text("holdToken"));
        assertThat(http.get(path, hdr).body().path("orderId").isNull()).isTrue();
        var a = createOrder(t, h);
        var g = http.get(path, hdr);
        assertThat(g.text("status")).isEqualTo("CONVERTED");
        assertThat(g.text("orderId")).isEqualTo(a.text("id"));
        webhook(t, a, "CANCELLED");
        g = http.get(path, hdr);
        assertThat(g.text("status")).isEqualTo("ACTIVE");
        assertThat(g.text("orderId")).isEqualTo(a.text("id"));
        clock.advance(1, ChronoUnit.SECONDS);
        var b = createOrder(t, h);
        assertThat(http.get(path, hdr).text("orderId")).isEqualTo(b.text("id"));
    }

    @Test
    void counterMayHoldTwentySeats() {
        var big = openShowtime(t, 25);
        UUID cashier = UUID.randomUUID();
        var h = holdAsCashier(t, cashier, big, big.seatIds().subList(0, 20).toArray(UUID[]::new));
        assertThat(h.status()).isEqualTo(201);
        var e = http.post("/api/v1/booking/holds/" + h.text("holdId") + "/seats", java.util.Map.of("seatIds", java.util.List.of(big.seat(21))),
                com.cinema.testsupport.TestHttp.bearer(cashierJwt(t, cashier)));
        assertThat(e.status()).isEqualTo(422);
        assertThat(e.code()).isEqualTo("MAX_SEATS_EXCEEDED");
        assertThat(e.body().path("details").path("max").asInt()).isEqualTo(20);
        var online = holdOnline(t, st, st.seatIds().subList(0, 9).toArray(UUID[]::new));
        assertThat(online.status()).isEqualTo(422);
        assertThat(online.body().path("details").path("max").asInt()).isEqualTo(8);
    }
}
