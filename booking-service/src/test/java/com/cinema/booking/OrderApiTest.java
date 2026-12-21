package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestResponse;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderApiTest extends BookingTestBase {

    TenantRef t;
    Opened st;
    TestResponse h;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 10);
        h = holdOnline(t, st, st.seat(1), st.seat(2));
    }

    @Test
    void createOrderMovesSeatsToPendingPayment() {
        var o = createOrder(t, h);
        assertThat(o.status()).isEqualTo(201);
        assertThat(o.text("status")).isEqualTo("PENDING_PAYMENT");
        assertThat(o.body().path("amount").asLong()).isEqualTo(75_000L + 95_000L);
        assertThat(o.text("payUrl")).startsWith("http://pay.test/pay/");
        assertThat(o.text("code")).matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{8}");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("PENDING_PAYMENT");
        assertThat(gateway.requests().get(0).ipnUrl()).endsWith("/api/v1/booking/payments/webhook");
        assertThat(gateway.requests().get(0).expiresInSeconds()).isEqualTo(900);
    }

    @Test
    void pausedBlocksNewOnlineOrder() {
        setOnlineSales(t, false);
        var o = createOrder(t, h);
        assertThat(o.status()).isEqualTo(409);
        assertThat(o.code()).isEqualTo("ONLINE_SALES_PAUSED");
        assertThat(gateway.requests()).isEmpty();
    }

    @Test
    void pausedStillReturnsExistingOrderAndAppliesWebhook() {
        var o = createOrder(t, h);
        assertThat(o.status()).isEqualTo(201);
        setOnlineSales(t, false);
        var again = createOrder(t, h);
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.text("id")).isEqualTo(o.text("id"));
        webhook(t, o, "SUCCESS");
        assertThat(getOrder(t, h, o.text("id")).text("status")).isEqualTo("PAID");
        var lookup = http.post("/api/v1/booking/tickets/lookup", java.util.Map.of("code", o.text("code"), "phone", "0901234567"), t.header());
        assertThat(lookup.status()).isEqualTo(200);
    }

    @Test
    void orderViewHasMovieSnapshotAndSeatType() {
        var o = createOrder(t, h);
        assertThat(o.status()).isEqualTo(201);
        for (var v : java.util.List.of(o, getOrder(t, h, o.text("id")))) {
            var s = v.body().path("showtime");
            assertThat(s.path("format").asString()).isEqualTo("2D");
            assertThat(s.path("language").asString()).isEqualTo("SUB");
            assertThat(s.path("ageRating").asString()).isEqualTo("T13");
            assertThat(s.path("posterUrl").asString()).isEqualTo("https://img.example.com/htcc.jpg");
            var types = new java.util.HashMap<String, String>();
            v.body().path("seats").forEach(x -> types.put(x.path("label").asString(), x.path("type").asString()));
            assertThat(types).containsExactlyInAnyOrderEntriesOf(java.util.Map.of("A1", "NORMAL", "A2", "VIP"));
        }
    }

    @Test
    void legacyInventoryWithoutSnapshotStillWorks() {
        var old = openShowtimeLegacy(t, 3);
        var o = createOrder(t, holdOnline(t, old, old.seat(1)));
        assertThat(o.status()).isEqualTo(201);
        var s = o.body().path("showtime");
        for (String f : java.util.List.of("format", "language", "ageRating", "posterUrl")) {
            assertThat(s.path(f).isNull()).as(f).isTrue();
        }
        assertThat(o.body().path("seats").get(0).path("type").asString()).isEqualTo("NORMAL");
    }

    @Test
    void returnUrlOrderIdPlaceholderIsFilled() {
        var o = createOrder(t, h, "http://" + t.slug() + ".localhost:4200/don/{orderId}/xac-nhan");
        assertThat(o.status()).isEqualTo(201);
        assertThat(gateway.requests().getLast().returnUrl())
                .isEqualTo("http://" + t.slug() + ".localhost:4200/don/" + o.text("id") + "/xac-nhan");
    }

    @Test
    void emailIsOptional() {
        var missing = new java.util.HashMap<String, Object>();
        missing.put("email", null);
        var o = createOrderWith(t, h, missing);
        assertThat(o.status()).isEqualTo(201);
        assertThat(o.body().path("email").isNull()).isTrue();
        var h2 = holdOnline(t, st, st.seat(3));
        var blank = createOrderWith(t, h2, java.util.Map.of("email", "   "));
        assertThat(blank.status()).isEqualTo(201);
        assertThat(blank.body().path("email").isNull()).isTrue();
    }

    @Test
    void invalidEmailRejected() {
        var r = createOrderWith(t, h, java.util.Map.of("email", "abc"));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
        var fields = r.body().path("details").path("fields");
        assertThat(fields.has("email")).isTrue();
        assertThat(fields.has("customerName")).isFalse();
        assertThat(fields.has("phone")).isFalse();
    }

    @Test
    void gatewayGetsOrderCodeAndDescription() {
        var o = createOrder(t, h);
        assertThat(gateway.requests().getLast().orderCode()).isEqualTo(o.text("code"));
        assertThat(gateway.requests().getLast().description()).isEqualTo("Vé xem phim · 2 ghế");
    }

    @Test
    void createOrderTwiceReturnsSameOrder() {
        var a = createOrder(t, h);
        var b = createOrder(t, h);
        assertThat(b.status()).isEqualTo(200);
        assertThat(b.text("id")).isEqualTo(a.text("id"));
        assertThat(gateway.createCalls()).isEqualTo(1);
    }

    @Test
    void returnUrlOutsideTenantIsRejected() {
        var e = createOrder(t, h, "https://evil.example/");
        assertThat(e.status()).isEqualTo(400);
        assertThat(e.code()).isEqualTo("RETURN_URL_NOT_ALLOWED");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
    }

    @Test
    void otherTenantSlugInReturnUrlRejected() {
        assertThat(createOrder(t, h, "http://rap-khac.localhost:4200/").code()).isEqualTo("RETURN_URL_NOT_ALLOWED");
    }

    @Test
    void gatewayDownRevertsSeatsToHeld() {
        gateway.failNext();
        var e = createOrder(t, h);
        assertThat(e.status()).isEqualTo(502);
        assertThat(e.code()).isEqualTo("PAYMENT_GATEWAY_UNAVAILABLE");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
        assertThat(createOrder(t, h).status()).isEqualTo(201);
    }

    @Test
    void pendingSeatNotReclaimableEvenAfterHoldTime() {
        createOrder(t, h);
        clock.advance(12, ChronoUnit.MINUTES);
        assertThat(holdOnline(t, st, st.seat(1)).code()).isEqualTo("SEAT_UNAVAILABLE");
    }

    @Test
    void invalidPhoneRejected() {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("holdId", h.text("holdId"));
        body.put("customerName", "A");
        body.put("phone", "123");
        body.put("email", "a@example.com");
        body.put("returnUrl", "http://localhost:4200/");
        var r = http.post("/api/v1/booking/orders", body, java.util.Map.of("X-Tenant", t.slug(), "X-Hold-Token", h.text("holdToken")));
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void getOrderNeedsHoldToken() {
        var o = createOrder(t, h);
        assertThat(getOrder(t, h, o.text("id")).text("status")).isEqualTo("PENDING_PAYMENT");
        var other = holdOnline(t, st, st.seat(5));
        assertThat(getOrder(t, other, o.text("id")).status()).isEqualTo(403);
    }

    @Test
    void concurrentCreateWaitsForPaymentUrl() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        gateway.blockNextCreate(entered, release);
        var first = java.util.concurrent.CompletableFuture.supplyAsync(() -> createOrder(t, h));
        assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        var second = java.util.concurrent.CompletableFuture.supplyAsync(() -> createOrder(t, h));
        Thread.sleep(300);
        release.countDown();
        var a = first.get(10, java.util.concurrent.TimeUnit.SECONDS);
        var b = second.get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(b.status()).isEqualTo(200);
        assertThat(b.text("id")).isEqualTo(a.text("id"));
        assertThat(b.text("payUrl")).isNotBlank();
    }

    private TestResponse cancel(TestResponse hold, String orderId, String token) {
        return http.post("/api/v1/booking/orders/" + orderId + "/cancel", null, Map.of("X-Tenant", t.slug(), "X-Hold-Token", token));
    }

    private TestResponse getHold(TestResponse hold) {
        return http.get("/api/v1/booking/holds/" + hold.text("holdId"), Map.of("X-Tenant", t.slug(), "X-Hold-Token", hold.text("holdToken")));
    }

    @Test
    void customerCancelReturnsSeatsToHold() {
        var o = createOrder(t, h);
        var c = cancel(h, o.text("id"), h.text("holdToken"));
        assertThat(c.status()).isEqualTo(200);
        assertThat(c.text("status")).isEqualTo("CANCELLED");
        assertThat(gateway.cancels()).containsExactly(o.text("paymentId"));
        var hold = getHold(h);
        assertThat(hold.status()).isEqualTo(200);
        assertThat(hold.text("status")).isEqualTo("ACTIVE");
        assertThat(hold.text("expiresAt")).isEqualTo(h.text("expiresAt"));
        assertThat(hold.body().path("seatIds")).hasSize(2);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
        var again = createOrder(t, h);
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.text("id")).isNotEqualTo(o.text("id"));
    }

    @Test
    void cancelAfterHoldExpiredFreesSeats() {
        var o = createOrder(t, h);
        clock.advance(11, ChronoUnit.MINUTES);
        assertThat(cancel(h, o.text("id"), h.text("holdToken")).status()).isEqualTo(200);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
        assertThat(OwnerSql.string("select status from hold where id = ?", java.util.UUID.fromString(h.text("holdId")))).isEqualTo("EXPIRED");
    }

    @Test
    void cancelWhenGatewaySaysPaidIs409() {
        var o = createOrder(t, h);
        gateway.setStatus(o.text("paymentId"), "SUCCESS");
        var c = cancel(h, o.text("id"), h.text("holdToken"));
        assertThat(c.status()).isEqualTo(409);
        assertThat(c.code()).isEqualTo("ORDER_ALREADY_PAID");
        assertThat(getOrder(t, h, o.text("id")).text("status")).isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void cancelRejections() {
        var o = createOrder(t, h);
        var other = holdOnline(t, st, st.seat(5));
        var bad = cancel(h, o.text("id"), other.text("holdToken"));
        assertThat(bad.status()).isEqualTo(403);
        assertThat(bad.code()).isEqualTo("HOLD_FORBIDDEN");
        gateway.failCancelOnce();
        var down = cancel(h, o.text("id"), h.text("holdToken"));
        assertThat(down.status()).isEqualTo(502);
        assertThat(down.code()).isEqualTo("PAYMENT_GATEWAY_UNAVAILABLE");
        assertThat(getOrder(t, h, o.text("id")).text("status")).isEqualTo("PENDING_PAYMENT");
        webhook(t, o, "SUCCESS");
        var paid = cancel(h, o.text("id"), h.text("holdToken"));
        assertThat(paid.status()).isEqualTo(409);
        assertThat(paid.code()).isEqualTo("ORDER_NOT_PENDING");
    }

    @Test
    void lateCancelledWebhookAfterCustomerCancelIsStale() {
        var o = createOrder(t, h);
        assertThat(cancel(h, o.text("id"), h.text("holdToken")).status()).isEqualTo(200);
        assertThat(webhook(t, o, "CANCELLED").status()).isEqualTo(200);
        assertThat(getOrder(t, h, o.text("id")).text("status")).isEqualTo("CANCELLED");
        var id = java.util.UUID.fromString(o.text("id"));
        assertThat(OwnerSql.count("select count(*) from order_event where order_id = ? and status = 'CANCELLED'", id)).isEqualTo(1);
        assertThat(OwnerSql.string("select note from order_event where order_id = ? and status = 'CANCELLED'", id))
                .isEqualTo("Khách hủy đơn để đổi ghế");
    }

    @Test
    void paymentStatusTellsFailedFromCancelled() {
        var o = createOrder(t, h);
        assertThat(o.text("paymentStatus")).isEqualTo("PENDING");
        webhook(t, o, "FAILED");
        var failed = getOrder(t, h, o.text("id"));
        assertThat(failed.text("status")).isEqualTo("CANCELLED");
        assertThat(failed.text("paymentStatus")).isEqualTo("FAILED");

        var h2 = holdOnline(t, st, st.seat(5));
        var o2 = createOrder(t, h2);
        webhook(t, o2, "CANCELLED");
        assertThat(getOrder(t, h2, o2.text("id")).text("paymentStatus")).isEqualTo("CANCELLED");
    }
}
