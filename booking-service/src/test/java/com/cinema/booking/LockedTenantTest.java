package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.jobs.PaymentReconcileJob;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.tenant.TenantResolver;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

/** Khóa rạp: không bắt đầu lượt bán mới; đơn, giỏ quầy và vé có trước lúc khóa vẫn xong việc. */
class LockedTenantTest extends BookingTestBase {

    private static final String LOCKED_MESSAGE = "Rạp đang bị khóa nên chưa làm được việc này. Bạn liên hệ chủ nền tảng nhé.";

    @Autowired
    TenantResolver resolver;

    @Autowired
    PaymentReconcileJob reconcileJob;

    final UUID cashier = UUID.randomUUID();
    TenantRef t;
    Opened st;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 10);
    }

    /** Khóa; bản nhớ slug (10 giây) còn nguyên như ngay sau lúc khóa. */
    private void lock() {
        syncTenant(t, "LOCKED", true);
    }

    /** Khóa đã lâu: bản nhớ slug hết hạn. */
    private void lockAndForgetSlug() {
        lock();
        ((Map<?, ?>) ReflectionTestUtils.getField(resolver, "cache")).clear();
    }

    private TestResponse lookup(TestResponse order) {
        return http.post("/api/v1/booking/tickets/lookup", Map.of("code", order.text("code"), "phone", "0901234567"), t.header());
    }

    private TestResponse addAsCashier(TestResponse hold, UUID... seats) {
        return http.post("/api/v1/booking/holds/" + hold.text("holdId") + "/seats", Map.of("seatIds", List.of(seats)),
                TestHttp.bearer(cashierJwt(t, cashier)));
    }

    private String seat(int n) {
        return statusOf(st.showtimeId(), st.seat(n));
    }

    private static void assertPaused(TestResponse r) {
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("ONLINE_SALES_PAUSED");
    }

    private static void assertLocked(TestResponse r) {
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("TENANT_LOCKED");
        assertThat(r.text("message")).isEqualTo(LOCKED_MESSAGE);
    }

    @Test
    void orderCreatedBeforeLockStillPaysAndShowsTicket() {
        var h = holdOnline(t, st, st.seat(1), st.seat(2));
        var o = createOrder(t, h);
        lockAndForgetSlug();

        var again = createOrder(t, h);
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.text("payUrl")).isEqualTo(o.text("payUrl"));
        assertThat(webhook(t, o, "SUCCESS").status()).isEqualTo(200);

        var paid = getOrder(t, h, o.text("id"));
        assertThat(paid.status()).isEqualTo(200);
        assertThat(paid.text("status")).isEqualTo("PAID");
        assertThat(paid.body().path("tickets").size()).isEqualTo(2);
        assertThat(seat(1)).isEqualTo("SOLD");
        assertThat(lookup(o).status()).isEqualTo(200);
        assertThat(lookup(o).text("qr")).startsWith("O.");
    }

    /** Khóa rơi đúng lúc đang gọi cổng: cả lần tạo đơn đó lẫn lần gửi lại đều phải ra cùng một đơn trả được. */
    @Test
    void orderBeingCreatedWhenLockedStillPays() throws Exception {
        var h = holdOnline(t, st, st.seat(1));
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        gateway.blockNextCreate(entered, release);
        TestResponse first;
        TestResponse second;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> createOrder(t, h));
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            lockAndForgetSlug();
            var b = pool.submit(() -> createOrder(t, h));
            release.countDown();
            first = a.get(20, TimeUnit.SECONDS);
            second = b.get(20, TimeUnit.SECONDS);
        }
        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.text("id")).isEqualTo(first.text("id"));
        webhook(t, first, "SUCCESS");
        assertThat(getOrder(t, h, first.text("id")).text("status")).isEqualTo("PAID");
    }

    @Test
    void lostWebhookIsStillReconciledWhenLocked() {
        var h = holdOnline(t, st, st.seat(1));
        var o = createOrder(t, h);
        lockAndForgetSlug();
        gateway.setStatus(o.text("paymentId"), "SUCCESS");
        clock.advance(18, ChronoUnit.MINUTES);
        reconcileJob.run();
        var paid = getOrder(t, h, o.text("id"));
        assertThat(paid.text("status")).isEqualTo("PAID");
        assertThat(paid.body().path("tickets").size()).isEqualTo(1);
    }

    @Test
    void lockedTenantRefusesNewOnlineHoldAndOrder() {
        var h = holdOnline(t, st, st.seat(1));
        lock();
        assertPaused(holdOnline(t, st, st.seat(2)));
        assertPaused(addSeats(t, h, st.seat(2)));
        assertPaused(createOrder(t, h));
        assertThat(gateway.requests()).isEmpty();
        assertThat(seat(2)).isEqualTo("AVAILABLE");
        assertThat(OwnerSql.count("select count(*) from orders where tenant_id = ?", t.id())).isZero();
        assertThat(removeSeat(t, h, st.seat(1)).status()).isEqualTo(200);
        assertThat(seat(1)).isEqualTo("AVAILABLE");
    }

    @Test
    void lockedTenantRefusesCounterHoldAndMoreSeats() {
        var h = holdAsCashier(t, cashier, st, st.seat(1), st.seat(2));
        lock();
        assertLocked(holdAsCashier(t, cashier, st, st.seat(3)));
        assertLocked(addAsCashier(h, st.seat(3)));
        assertThat(seat(3)).isEqualTo("AVAILABLE");

        var auth = TestHttp.bearer(cashierJwt(t, cashier));
        String hold = "/api/v1/booking/holds/" + h.text("holdId");
        assertThat(http.delete(hold + "/seats/" + st.seat(1), auth).status()).isEqualTo(200);
        assertThat(http.delete(hold, auth).status()).isEqualTo(204);
        assertThat(seat(2)).isEqualTo("AVAILABLE");
    }

    @Test
    void counterHoldTakenBeforeLockCanBePaid() {
        var auth = TestHttp.bearer(cashierJwt(t, cashier));
        Map<String, Object> body = Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(st.seat(1)), "holdId", UUID.randomUUID());
        var h = http.post("/api/v1/booking/holds", body, auth);
        assertThat(h.status()).isEqualTo(201);
        lock();

        // Quầy mất phản hồi nên gửi lại cùng mã: vẫn nhận đúng giỏ cũ.
        var again = http.post("/api/v1/booking/holds", body, auth);
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.text("holdId")).isEqualTo(h.text("holdId"));

        var sold = counterOrder(t, cashier, h, "CASH");
        assertThat(sold.status()).isEqualTo(201);
        assertThat(sold.text("status")).isEqualTo("PAID");
        assertThat(sold.body().path("tickets").size()).isEqualTo(1);
    }

    @Test
    void lockedTenantStillChecksInAndRefunds() {
        var used = paidOnlineOrder(t, st, st.seat(1));
        var refunded = paidOnlineOrder(t, st, st.seat(2));
        lockAndForgetSlug();
        assertThat(checkin(t, used.text("qr"), st.showtimeId()).text("result")).isEqualTo("VALID");

        var r = http.post("/api/v1/booking/admin/orders/" + refunded.text("id") + "/refund", Map.of("reason", "Khách đổi suất"),
                TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("order").path("status").asString()).isEqualTo("REFUNDED");
        assertThat(gateway.refunds()).containsExactly(refunded.text("paymentId"));
        assertThat(seat(2)).isEqualTo("AVAILABLE");
    }

    @Test
    void customerCanCancelPendingOrderWhenLocked() {
        var h = holdOnline(t, st, st.seat(1));
        var o = createOrder(t, h);
        lockAndForgetSlug();
        var cancelled = http.post("/api/v1/booking/orders/" + o.text("id") + "/cancel", null,
                Map.of("X-Tenant", t.slug(), "X-Hold-Token", h.text("holdToken")));
        assertThat(cancelled.status()).isEqualTo(200);
        assertThat(cancelled.text("status")).isEqualTo("CANCELLED");
        assertThat(gateway.cancels()).containsExactly(o.text("paymentId"));
        assertPaused(createOrder(t, h));
    }

    @Test
    void unlockSellsAgain() {
        lock();
        assertPaused(holdOnline(t, st, st.seat(1)));
        assertLocked(holdAsCashier(t, cashier, st, st.seat(2)));
        syncTenant(t, "ACTIVE", true);
        assertThat(createOrder(t, holdOnline(t, st, st.seat(1))).status()).isEqualTo(201);
        assertThat(counterOrder(t, cashier, holdAsCashier(t, cashier, st, st.seat(2)), "CASH").status()).isEqualTo(201);
    }

    @Test
    void unknownTenantIsStillRejected() {
        var stranger = Map.of("X-Tenant", unique("khong-co"));
        var body = Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(st.seat(1)));
        assertThat(http.post("/api/v1/booking/holds", body, stranger).code()).isEqualTo("TENANT_NOT_FOUND");
        assertThat(http.post("/api/v1/booking/holds", body, stranger).status()).isEqualTo(404);
        assertThat(http.post("/api/v1/booking/holds", body, Map.of()).code()).isEqualTo("TENANT_NOT_FOUND");
        assertThat(seat(1)).isEqualTo("AVAILABLE");
    }
}
