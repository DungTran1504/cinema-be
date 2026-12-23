package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.cinema.booking.seatmap.ShowtimeLock;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.tenant.TenantContext;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class HoldApiTest extends BookingTestBase {

    @Autowired
    ShowtimeLock lock;
    @Autowired
    TransactionTemplate tx;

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

    @Test
    void clientHoldIdIsIdempotent() {
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        var first = holdWithId(t, cashier, st, x, st.seat(1), st.seat(2));
        assertThat(first.status()).isEqualTo(201);
        assertThat(first.text("holdId")).isEqualTo(x.toString());
        clock.advance(1, ChronoUnit.MINUTES);
        var again = holdWithId(t, cashier, st, x, st.seat(1), st.seat(2));
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.text("holdId")).isEqualTo(x.toString());
        assertThat(again.text("expiresAt")).isEqualTo(first.text("expiresAt"));
        assertThat(again.text("status")).isEqualTo("ACTIVE");
        var otherSeats = holdWithId(t, cashier, st, x, st.seat(3));
        assertThat(otherSeats.status()).isEqualTo(201);
        assertThat(seatIds(otherSeats)).containsExactlyInAnyOrder(st.seat(1).toString(), st.seat(2).toString());
        assertThat(statusOf(st.showtimeId(), st.seat(3))).isEqualTo("AVAILABLE");
        assertThat(holdsOf(st)).isEqualTo(1);
    }

    @Test
    void clientHoldIdOfAnotherCashierIsForbidden() {
        UUID x = UUID.randomUUID();
        holdWithId(t, UUID.randomUUID(), st, x, st.seat(1));
        var e = holdWithId(t, UUID.randomUUID(), st, x, st.seat(2));
        assertThat(e.status()).isEqualTo(403);
        assertThat(e.code()).isEqualTo("HOLD_FORBIDDEN");
        assertThat(e.body().toString()).doesNotContain(st.seat(1).toString(), st.seat(2).toString());
        assertThat(statusOf(st.showtimeId(), st.seat(2))).isEqualTo("AVAILABLE");
    }

    @Test
    void clientHoldIdOfOnlineHoldIsForbidden() {
        var online = holdOnline(t, st, st.seat(1));
        var e = holdWithId(t, UUID.randomUUID(), st, UUID.fromString(online.text("holdId")), st.seat(2));
        assertThat(e.status()).isEqualTo(403);
        assertThat(e.code()).isEqualTo("HOLD_FORBIDDEN");
        assertThat(e.body().toString()).doesNotContain(st.seat(1).toString());
        assertThat(statusOf(st.showtimeId(), st.seat(2))).isEqualTo("AVAILABLE");
    }

    @Test
    void clientHoldIdOfOtherTenantIsConflict() {
        UUID x = UUID.randomUUID();
        holdWithId(t, UUID.randomUUID(), st, x, st.seat(1));
        var other = tenant();
        var otherSt = openShowtime(other, 5);
        assertIdTaken(holdWithId(other, UUID.randomUUID(), otherSt, x, otherSt.seat(1)), otherSt);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
    }

    @Test
    void clientHoldIdOnOtherShowtimeIsConflict() {
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        holdWithId(t, cashier, st, x, st.seat(1));
        var otherSt = openShowtime(t, 5);
        assertIdTaken(holdWithId(t, cashier, otherSt, x, otherSt.seat(1)), otherSt);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
    }

    @Test
    void releasedClientHoldIdIsGone() {
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        holdWithId(t, cashier, st, x, st.seat(1));
        assertThat(http.delete("/api/v1/booking/holds/" + x, TestHttp.bearer(cashierJwt(t, cashier))).status()).isEqualTo(204);
        assertGone(holdWithId(t, cashier, st, x, st.seat(1)));
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
    }

    @Test
    void expiredClientHoldIdIsGoneEvenBeforeCleanup() {
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        holdWithId(t, cashier, st, x, st.seat(1));
        clock.advance(10, ChronoUnit.MINUTES);
        assertGone(holdWithId(t, cashier, st, x, st.seat(1)));
        assertThat(OwnerSql.string("select status from hold where id = ?", x)).isEqualTo("ACTIVE");
    }

    @Test
    void soldClientHoldIdIsGone() {
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        var h = holdWithId(t, cashier, st, x, st.seat(1));
        assertThat(counterOrder(t, cashier, h, "CASH").status()).isEqualTo(201);
        assertGone(holdWithId(t, cashier, st, x, st.seat(2)));
        assertThat(statusOf(st.showtimeId(), st.seat(2))).isEqualTo("AVAILABLE");
    }

    @Test
    void clientHoldIdStillAnswersAfterSalesClose() {
        var soon = openShowtime(t, 5, 0, clock.instant().minus(14, ChronoUnit.MINUTES));
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        var first = holdWithId(t, cashier, soon, x, soon.seat(1));
        clock.advance(2, ChronoUnit.MINUTES);
        var again = holdWithId(t, cashier, soon, x, soon.seat(1));
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.text("expiresAt")).isEqualTo(first.text("expiresAt"));
        assertThat(holdWithId(t, cashier, soon, UUID.randomUUID(), soon.seat(2)).code()).isEqualTo("SALES_CLOSED");
    }

    @Test
    void rejectedCreateLeavesIdUsable() {
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        paidOnlineOrder(t, st, st.seat(1));
        var rejected = holdWithId(t, cashier, st, x, st.seat(1), st.seat(2));
        assertThat(rejected.status()).isEqualTo(409);
        assertThat(rejected.code()).isEqualTo("SEAT_UNAVAILABLE");
        assertThat(rejected.body().path("details").path("seatIds").size()).isEqualTo(1);
        var h = holdWithId(t, cashier, st, x, st.seat(2));
        assertThat(h.status()).isEqualTo(201);
        assertThat(h.text("holdId")).isEqualTo(x.toString());
    }

    @Test
    void concurrentSameClientHoldId() {
        UUID cashier = UUID.randomUUID();
        UUID x = UUID.randomUUID();
        var both = whileShowtimeLocked(() -> holdWithId(t, cashier, st, x, st.seat(1)), () -> holdWithId(t, cashier, st, x, st.seat(1)));
        assertThat(both).extracting(TestResponse::status).containsExactly(201, 201);
        assertThat(both).extracting(r -> r.text("holdId")).containsOnly(x.toString());
        assertThat(holdsOf(st)).isEqualTo(1);
    }

    @Test
    void onlineClientHoldIdIsIgnored() {
        UUID x = UUID.randomUUID();
        var h = http.post("/api/v1/booking/holds", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(st.seat(1)), "holdId", x), t.header());
        assertThat(h.status()).isEqualTo(201);
        assertThat(h.text("holdId")).isNotEqualTo(x.toString());
    }

    private TestResponse holdWithId(TenantRef t, UUID cashier, Opened st, UUID holdId, UUID... seats) {
        return http.post("/api/v1/booking/holds", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(seats), "holdId", holdId),
                TestHttp.bearer(cashierJwt(t, cashier)));
    }

    private static void assertGone(TestResponse r) {
        assertThat(r.status()).isEqualTo(410);
        assertThat(r.code()).isEqualTo("HOLD_EXPIRED");
    }

    private void assertIdTaken(TestResponse r, Opened wanted) {
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("HOLD_ID_TAKEN");
        assertThat(r.body().path("details").size()).isZero();
        assertThat(r.body().toString()).doesNotContain(st.showtimeId().toString(), st.seat(1).toString());
        assertThat(statusOf(wanted.showtimeId(), wanted.seat(1))).isEqualTo("AVAILABLE");
        assertThat(holdsOf(wanted)).isZero();
    }

    private static List<String> seatIds(TestResponse hold) {
        List<String> ids = new ArrayList<>();
        hold.body().path("seatIds").forEach(n -> ids.add(n.asString()));
        return ids;
    }

    private static long holdsOf(Opened st) {
        return OwnerSql.count("select count(*) from hold where showtime_id = ?", st.showtimeId());
    }

    /** Giữ khóa suất tới khi mọi yêu cầu cùng xếp hàng, để chúng thật sự chồng nhau. */
    @SafeVarargs
    private List<TestResponse> whileShowtimeLocked(Callable<TestResponse>... calls) {
        List<Future<TestResponse>> sent = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            TenantContext.set(t.id());
            tx.executeWithoutResult(s -> {
                lock.lock(st.showtimeId());
                for (var c : calls) {
                    sent.add(pool.submit(c));
                }
                awaitLockWaiters(calls.length);
            });
        } finally {
            TenantContext.clear();
        }
        return sent.stream().map(Future::resultNow).toList();
    }

    private static void awaitLockWaiters(int expected) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (OwnerSql.count("select count(distinct pid) from pg_locks where not granted") < expected) {
            assertThat(System.nanoTime()).as("chờ %d yêu cầu kẹt khóa suất", expected).isLessThan(deadline);
            Thread.onSpinWait();
        }
    }
}
