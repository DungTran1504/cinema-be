package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.jobs.InvariantMetrics;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestJwt;
import com.cinema.testsupport.TestResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** DB dùng chung với lớp test khác: số đếm xuyên rạp luôn so với lúc trước. */
class PlatformStatsApiTest extends BookingTestBase {

    /** Đầu tháng 3 và đầu tháng 2 năm 2031, giờ VN. */
    private static final Instant MARCH = Instant.parse("2031-02-28T17:00:00Z");
    private static final Instant FEBRUARY = Instant.parse("2031-01-31T17:00:00Z");
    private static final Instant NOW = Instant.parse("2031-03-15T05:00:00Z");
    private static final Instant SAME_MOMENT = Instant.parse("2031-02-15T05:00:00Z");
    private static final Duration MICRO = Duration.ofNanos(1000);

    @Autowired
    InvariantMetrics invariants;

    private static String path() {
        return "/internal/stats/platform?from=" + MARCH + "&previousFrom=" + FEBRUARY + "&previousTo=" + SAME_MOMENT
                + "&since=" + NOW.minus(Duration.ofHours(24));
    }

    private JsonNode stats() {
        var r = http.get(path(), internal());
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        return r.body();
    }

    private static JsonNode of(JsonNode stats, TenantRef t) {
        for (var row : stats.path("tenants")) {
            if (row.path("tenantId").asString().equals(t.id().toString())) {
                return row;
            }
        }
        throw new AssertionError("không có rạp " + t.id() + " trong " + stats);
    }

    private static UUID id(TestResponse order) {
        return UUID.fromString(order.text("id"));
    }

    private static void paidAt(TestResponse order, Instant at) {
        OwnerSql.update("update orders set paid_at = ? where id = ?", at, id(order));
    }

    private void staffRefund(TenantRef t, TestResponse order) {
        var r = http.post("/api/v1/booking/admin/orders/" + order.text("id") + "/refund", Map.of("reason", "Khách đổi suất"),
                TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
        assertThat(r.body().path("order").path("status").asString()).as(r.body().toString()).isEqualTo("REFUNDED");
    }

    @Test
    void ticketsAndRevenuePerTenant() {
        clock.setInstant(NOW);
        var a = tenant();
        var st = openShowtime(a, 8);
        paidAt(paidOnlineOrder(a, st, st.seat(1), st.seat(2)), MARCH);
        UUID cashier = UUID.randomUUID();
        var counter = counterOrder(a, cashier, holdAsCashier(a, cashier, st, st.seat(3)), "CASH");
        OwnerSql.update("update ticket set status = 'USED' where order_id = ?", id(counter));
        paidAt(paidOnlineOrder(a, st, st.seat(4)), MARCH.minus(MICRO));
        staffRefund(a, paidOnlineOrder(a, st, st.seat(5), st.seat(6)));
        var b = tenant();
        var other = openShowtime(b, 3);
        paidOnlineOrder(b, other, other.seat(2));

        var s = stats();
        assertThat(of(s, a).path("tickets").asLong()).isEqualTo(3L);
        assertThat(of(s, a).path("revenue").asLong()).isEqualTo(170_000L + 75_000L);
        assertThat(of(s, b).path("tickets").asLong()).isEqualTo(1L);
        assertThat(of(s, b).path("revenue").asLong()).isEqualTo(95_000L);
    }

    @Test
    void previousTicketsStopAtSameMoment() {
        clock.setInstant(SAME_MOMENT);
        long before = stats().path("previousTickets").asLong();
        var a = tenant();
        var st = openShowtime(a, 8);
        paidAt(paidOnlineOrder(a, st, st.seat(1), st.seat(2)), FEBRUARY);
        paidAt(paidOnlineOrder(a, st, st.seat(3)), FEBRUARY.minus(MICRO));
        paidAt(paidOnlineOrder(a, st, st.seat(4)), SAME_MOMENT);
        var refunded = paidOnlineOrder(a, st, st.seat(5));
        staffRefund(a, refunded);
        paidAt(refunded, FEBRUARY);
        var b = tenant();
        var other = openShowtime(b, 3);
        paidAt(paidOnlineOrder(b, other, other.seat(1)), SAME_MOMENT.minus(MICRO));

        assertThat(stats().path("previousTickets").asLong() - before).isEqualTo(3L);
    }

    @Test
    void paymentsCountOnlyFinishedOnes() {
        clock.setInstant(NOW);
        var before = stats().path("payments");
        var t = tenant();
        var st = openShowtime(t, 8);
        Instant since = NOW.minus(Duration.ofHours(24));
        paidOnlineOrder(t, st, st.seat(1));
        createdAt(paidOnlineOrder(t, st, st.seat(2)), since);
        createdAt(paidOnlineOrder(t, st, st.seat(3)), since.minus(MICRO));
        ended(t, st, st.seat(4), "FAILED");
        createdAt(ended(t, st, st.seat(5), "FAILED"), since.minus(MICRO));
        ended(t, st, st.seat(6), "CANCELLED");
        createOrder(t, holdOnline(t, st, st.seat(7)));

        var after = stats().path("payments");
        assertThat(after.path("failed").asLong() - before.path("failed").asLong()).isEqualTo(1L);
        assertThat(after.path("total").asLong() - before.path("total").asLong()).isEqualTo(3L);
    }

    private TestResponse ended(TenantRef t, Opened st, UUID seat, String status) {
        var o = createOrder(t, holdOnline(t, st, seat));
        assertThat(webhook(t, o, status).status()).isEqualTo(200);
        return o;
    }

    private static void createdAt(TestResponse order, Instant at) {
        OwnerSql.update("update payment set created_at = ? where order_id = ?", at, id(order));
    }

    /** Mỗi loại lệch một số khác nhau để thấy ngay nếu gán nhầm trường. */
    @Test
    void stuckComesFromInvariants() {
        clock.setInstant(NOW);
        invariants.refresh();
        var before = stats().path("stuck");
        var t = tenant();
        var st = openShowtime(t, 8);
        var refund = createOrder(t, holdOnline(t, st, st.seat(1)));
        OwnerSql.update("update orders set status = 'REFUND_PENDING', updated_at = ? where id = ?", NOW.minus(Duration.ofHours(1)), id(refund));
        var pending = List.of(createOrder(t, holdOnline(t, st, st.seat(2))), createOrder(t, holdOnline(t, st, st.seat(3))));
        pending.forEach(o -> OwnerSql.update("update orders set payment_expires_at = ? where id = ?", NOW.minus(Duration.ofHours(1)), id(o)));
        var ticketless = List.of(paidOnlineOrder(t, st, st.seat(4)), paidOnlineOrder(t, st, st.seat(5)), paidOnlineOrder(t, st, st.seat(6)));
        ticketless.forEach(o -> OwnerSql.update("delete from ticket where order_id = ?", id(o)));

        var notMeasuredYet = stats().path("stuck");
        invariants.refresh();
        var after = stats().path("stuck");
        // Không để lại đơn hỏng cho lớp test khác.
        OwnerSql.update("update orders set status = 'REFUNDED' where showtime_id = ?", st.showtimeId());
        invariants.refresh();

        assertThat(notMeasuredYet).as("chưa đo lại thì vẫn là số cũ").isEqualTo(before);
        assertThat(grown(before, after, "refunds")).isEqualTo(1L);
        assertThat(grown(before, after, "pendingOrders")).isEqualTo(2L);
        assertThat(grown(before, after, "missingTickets")).isEqualTo(3L);
        assertThat(grown(before, after, "doubleSold")).isZero();
        assertThat(stats().path("stuck")).isEqualTo(before);
    }

    private static long grown(JsonNode before, JsonNode after, String field) {
        assertThat(after.has(field)).as(field).isTrue();
        return after.path(field).asLong() - before.path(field).asLong();
    }

    /** "Chưa đo" khác "không có đơn kẹt": không được báo 0. */
    @Test
    void stuckIsNullBeforeFirstMeasurement() {
        assertThat(new InvariantMetrics(null, clock, new SimpleMeterRegistry()).stuck()).isNull();
    }

    @Test
    void requiresInternalToken() {
        for (var headers : List.of(Map.<String, String>of(), Map.of("X-Internal-Token", "sai"), TestHttp.bearer(TestJwt.platformAdmin()))) {
            assertThat(http.get(path(), headers).status()).isEqualTo(401);
        }
        assertThat(http.get(path(), internal()).status()).isEqualTo(200);
    }
}
