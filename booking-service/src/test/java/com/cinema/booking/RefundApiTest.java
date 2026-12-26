package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.booking.support.RedisSubscriber;
import com.cinema.testsupport.CinemaContainers;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestJwt;
import com.cinema.testsupport.TestResponse;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/** Chủ rạp, quản lý cụm hủy đơn đã bán: vé hết hiệu lực, ghế bán lại, tiền trả lại khách đúng một lần. */
class RefundApiTest extends BookingTestBase {

    private static final String ORDERS = "/api/v1/booking/admin/orders/";
    private static final String REASON = "Khách đổi suất";

    @Autowired
    RedisConnectionFactory redis;

    TenantRef t;
    Opened st;
    String owner;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 10);
        owner = named("TENANT_OWNER", "Lâm Hà");
    }

    /** Đơn còn chờ hoàn mà để lại thì job đối soát ở lớp test khác (chung DB) sẽ nhặt phải. */
    @AfterEach
    void settleRefunds() {
        OwnerSql.update("update orders set status = 'REFUNDED' where tenant_id = ? and status = 'REFUND_PENDING'", t.id());
    }

    private String named(String role, String name, UUID... cinemas) {
        return TestJwt.issue(UUID.randomUUID(), t.id(), List.of(role), List.of(cinemas), name);
    }

    private TestResponse refund(String jwt, TestResponse order, Object reason) {
        return http.post(ORDERS + order.text("id") + "/refund", Map.of("reason", reason), TestHttp.bearer(jwt));
    }

    private TestResponse refund(String jwt, TestResponse order) {
        return refund(jwt, order, REASON);
    }

    private TestResponse sellAtCounter(UUID... seats) {
        UUID cashier = UUID.randomUUID();
        var o = counterOrder(t, cashier, holdAsCashier(t, cashier, st, seats), "CASH");
        assertThat(o.status()).isEqualTo(201);
        return o;
    }

    private static UUID id(TestResponse order) {
        return UUID.fromString(order.text("id"));
    }

    private static String orderStatus(TestResponse order) {
        return OwnerSql.string("select status from orders where id = ?", id(order));
    }

    private static long tickets(TestResponse order, String status) {
        return OwnerSql.count("select count(*) from ticket where order_id = ? and status = ?", id(order), status);
    }

    private String seat(int n) {
        return statusOf(st.showtimeId(), st.seat(n));
    }

    private static void assertRejected(TestResponse r, int status, String code) {
        assertThat(r.status()).as(r.body().toString()).isEqualTo(status);
        assertThat(r.code()).isEqualTo(code);
    }

    private static List<String> notes(TestResponse detail) {
        List<String> notes = new ArrayList<>();
        detail.body().path("events").forEach(e -> notes.add(e.path("status").asString() + ": " + e.path("note").asString()));
        return notes;
    }

    /** Đơn còn nguyên: đã trả tiền, vé vào cửa được, ghế vẫn là ghế đã bán, cổng không nhận lệnh nào. */
    private void assertUntouched(TestResponse order, int... seats) {
        assertThat(orderStatus(order)).isEqualTo("PAID");
        assertThat(tickets(order, "VOID")).isZero();
        for (int n : seats) {
            assertThat(seat(n)).isEqualTo("SOLD");
        }
        assertThat(OwnerSql.count("select count(*) from order_event where order_id = ? and status like 'REFUND%'", id(order))).isZero();
        assertThat(gateway.refundCalls()).isEmpty();
    }

    @Test
    void onlineOrderVoidsTicketsFreesSeatsAndRefunds() {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var r = refund(owner, o, "  Khách đổi suất \n");
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        var view = r.body().path("order");
        assertThat(view.path("status").asString()).isEqualTo("REFUNDED");
        assertThat(view.path("qr").isNull()).isTrue();
        assertThat(view.path("tickets").size()).isEqualTo(2);
        view.path("tickets").forEach(v -> {
            assertThat(v.path("status").asString()).isEqualTo("VOID");
            assertThat(v.path("qr").isNull()).isTrue();
        });
        assertThat(view.path("paidAt").asString()).isEqualTo(o.text("paidAt"));
        assertThat(Instant.parse(view.path("refundedAt").asString())).isEqualTo(clock.instant());
        assertThat(seat(1)).isEqualTo("AVAILABLE");
        assertThat(seat(2)).isEqualTo("AVAILABLE");
        assertThat(gateway.refundCalls()).containsExactly(o.text("paymentId"));
        assertThat(notes(r)).endsWith("REFUND_PENDING: Lâm Hà · Khách đổi suất", "REFUNDED: Đã hoàn tiền qua cổng thanh toán");
        assertThat(checkin(t, o.text("qr"), null).text("result")).isEqualTo("VOID");
        assertThat(http.get(ORDERS + o.text("id"), TestHttp.bearer(owner)).body()).isEqualTo(r.body());
    }

    @Test
    void counterOrderIsRefundedWithoutGateway() {
        var o = sellAtCounter(st.seat(1), st.seat(2));
        // Token phát từ bản core-api cũ không có tên.
        var r = refund(staffJwt(t, "CINEMA_MANAGER", st.cinemaId()), o);
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        assertThat(r.body().path("order").path("status").asString()).isEqualTo("REFUNDED");
        assertThat(notes(r)).endsWith("REFUNDED: Nhân viên · Khách đổi suất");
        assertThat(notes(r)).noneMatch(n -> n.startsWith("REFUND_PENDING"));
        assertThat(tickets(o, "VOID")).isEqualTo(2);
        assertThat(seat(1)).isEqualTo("AVAILABLE");
        assertThat(gateway.refundCalls()).isEmpty();
    }

    @Test
    void usedTicketBlocksWholeOrder() {
        for (var o : List.of(paidOnlineOrder(t, st, st.seat(1), st.seat(2)), sellAtCounter(st.seat(3), st.seat(4)))) {
            var tickets = o.body().path("tickets");
            assertThat(checkin(t, tickets.get(1).path("qr").asString(), null).text("result")).isEqualTo("VALID");
            var r = refund(owner, o);
            assertRejected(r, 409, "TICKET_USED");
            var labels = r.body().path("details").path("seatLabels");
            assertThat(labels.size()).isEqualTo(1);
            assertThat(labels.get(0).asString()).isEqualTo(tickets.get(1).path("seatLabel").asString());
            assertUntouched(o);
            assertThat(checkin(t, tickets.get(0).path("qr").asString(), null).text("result")).isEqualTo("VALID");
        }
        for (int n = 1; n <= 4; n++) {
            assertThat(seat(n)).isEqualTo("SOLD");
        }
    }

    @Test
    void checkinAndRefundNeverBothWin() throws Exception {
        // Ký token trước: ký trong luồng thì bên hủy luôn chạy trước vài mili giây.
        var checker = TestHttp.bearer(staffJwt(t, "TICKET_CHECKER"));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 20; i++) {
                var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2), st.seat(3));
                var start = new CyclicBarrier(2);
                // Từ "hủy trước" tới "soát trước", lệch nhau từng bước 0,2 ms.
                long lag = (i - 10) * 200_000L;
                Future<TestResponse> scan = pool.submit(() -> {
                    start.await();
                    LockSupport.parkNanos(Math.max(lag, 0));
                    return http.post("/api/v1/booking/checkin", Map.of("qr", o.text("qr")), checker);
                });
                Future<TestResponse> cancel = pool.submit(() -> {
                    start.await();
                    LockSupport.parkNanos(Math.max(-lag, 0));
                    return refund(owner, o);
                });
                String result = scan.get(20, TimeUnit.SECONDS).text("result") + "/" + cancel.get(20, TimeUnit.SECONDS).status();
                assertThat(result).as("lượt %d", i).isIn("VALID/409", "VOID/200");
                boolean admitted = result.startsWith("VALID");
                assertThat(orderStatus(o)).isEqualTo(admitted ? "PAID" : "REFUNDED");
                assertThat(tickets(o, admitted ? "USED" : "VOID")).isEqualTo(3);
                assertThat(gateway.refunds().contains(o.text("paymentId"))).isEqualTo(!admitted);
                st = openShowtime(t, 10);
            }
        }
    }

    /**
     * Chạy {@code call} khi một giao dịch khác đã đổi vé của đơn mà chưa commit: chờ tới lúc call bị khóa rồi mới commit.
     */
    private TestResponse whileTicketsBecome(String status, TestResponse order, Callable<TestResponse> call) throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor();
             var c = DriverManager.getConnection(CinemaContainers.jdbcUrl(), "cinema_owner", "owner")) {
            c.setAutoCommit(false);
            try (var ps = c.prepareStatement("update booking.ticket set status = ?, used_at = case ? when 'USED' then now() end where order_id = ?")) {
                ps.setString(1, status);
                ps.setString(2, status);
                ps.setObject(3, id(order));
                assertThat(ps.executeUpdate()).isPositive();
            }
            Future<TestResponse> f = pool.submit(call);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!f.isDone() && OwnerSql.count("select count(*) from pg_locks where not granted") == 0) {
                assertThat(System.nanoTime()).isLessThan(deadline);
                Thread.sleep(10);
            }
            c.commit();
            return f.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void scanWaitingBehindRefundSaysVoid() throws Exception {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        assertThat(whileTicketsBecome("VOID", o, () -> checkin(t, o.text("qr"), null)).text("result")).isEqualTo("VOID");
        var other = paidOnlineOrder(t, st, st.seat(3), st.seat(4));
        var scan = whileTicketsBecome("USED", other, () -> checkin(t, other.text("qr"), null));
        assertThat(scan.text("result")).isEqualTo("ALREADY_USED");
        assertThat(scan.text("usedAt")).isNotBlank();
    }

    /** Giữ vé giữa của đơn 3 vé: hai bên khóa ngược thứ tự thì mỗi bên nắm một đầu và khóa chéo nhau, cửa nhận lỗi 500. */
    @Test
    void scanAndRefundLockTicketsInSameOrder() throws Exception {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2), st.seat(3));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor();
             var c = DriverManager.getConnection(CinemaContainers.jdbcUrl(), "cinema_owner", "owner")) {
            c.setAutoCommit(false);
            try (var ps = c.prepareStatement("""
                    select id from booking.ticket
                    where id = (select id from booking.ticket where order_id = ? order by id offset 1 limit 1) for update""")) {
                ps.setObject(1, id(o));
                ps.execute();
            }
            var scan = pool.submit(() -> checkin(t, o.text("qr"), null));
            awaitBlocked(1);
            var refund = pool.submit(() -> refund(owner, o));
            awaitBlocked(2);
            c.commit();
            assertThat(scan.get(15, TimeUnit.SECONDS).text("result")).isEqualTo("VALID");
            assertRejected(refund.get(15, TimeUnit.SECONDS), 409, "TICKET_USED");
        }
    }

    private static void awaitBlocked(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (OwnerSql.count("select count(*) from pg_locks where not granted") < expected) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    @Test
    void refundWaitingBehindScanIsRejected() throws Exception {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        assertRejected(whileTicketsBecome("USED", o, () -> refund(owner, o)), 409, "TICKET_USED");
        assertUntouched(o, 1, 2);
    }

    @Test
    void afterStartOnlyOwner() {
        Instant startsAt = clock.instant().plusSeconds(3600);
        st = openShowtime(t, 10, 0, startsAt);
        String manager = staffJwt(t, "CINEMA_MANAGER", st.cinemaId());
        var before = paidOnlineOrder(t, st, st.seat(1));
        var atStart = paidOnlineOrder(t, st, st.seat(2));
        var after = sellAtCounter(st.seat(3));
        var used = sellAtCounter(st.seat(4));
        OwnerSql.update("update ticket set status = 'USED', used_at = now() where order_id = ?", id(used));
        clock.setInstant(startsAt.minusMillis(1));
        assertThat(refund(manager, before).status()).isEqualTo(200);
        clock.setInstant(startsAt);
        gateway.refundCalls().clear();
        for (var o : List.of(atStart, after)) {
            assertRejected(refund(manager, o), 409, "SHOWTIME_STARTED");
            assertUntouched(o);
        }
        assertThat(seat(2)).isEqualTo("SOLD");
        assertThat(refund(owner, atStart).status()).isEqualTo(200);
        clock.setInstant(startsAt.plusSeconds(3 * 3600));
        assertRejected(refund(manager, after), 409, "SHOWTIME_STARTED");
        // Vừa quá giờ vừa có vé đã soát: báo vé đã soát, vì nhờ chủ rạp cũng không hủy được.
        assertRejected(refund(manager, used), 409, "TICKET_USED");
        // Kiêm hai vai trò thì tính là chủ rạp.
        String both = TestJwt.issue(UUID.randomUUID(), t.id(), List.of("CINEMA_MANAGER", "TENANT_OWNER"), List.of());
        assertThat(refund(both, after).status()).isEqualTo(200);
        assertThat(seat(3)).isEqualTo("AVAILABLE");
    }

    @Test
    void repeatRefundCallsGatewayOnce() throws Exception {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CyclicBarrier(4);
            List<Future<TestResponse>> all = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                all.add(pool.submit(() -> {
                    start.await();
                    return refund(owner, o);
                }));
            }
            for (var f : all) {
                assertThat(f.get(20, TimeUnit.SECONDS).status()).isEqualTo(200);
            }
        }
        var again = refund(owner, o, "Bấm lại lần nữa");
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.body().path("order").path("status").asString()).isEqualTo("REFUNDED");
        assertThat(gateway.refundCalls()).containsExactly(o.text("paymentId"));
        assertThat(OwnerSql.count("select count(*) from order_event where order_id = ? and status like 'REFUND%'", id(o))).isEqualTo(2);

        // Còn chờ hoàn mà bấm lại: trả đơn hiện tại, việc hoàn để job làm.
        var stuck = paidOnlineOrder(t, st, st.seat(3));
        gateway.down(true);
        assertThat(refund(owner, stuck).body().path("order").path("status").asString()).isEqualTo("REFUND_PENDING");
        var retry = refund(owner, stuck);
        assertThat(retry.status()).isEqualTo(200);
        assertThat(retry.body().path("order").path("status").asString()).isEqualTo("REFUND_PENDING");
        assertThat(gateway.refundCalls()).containsExactly(o.text("paymentId"), stuck.text("paymentId"));

        var counter = sellAtCounter(st.seat(4));
        assertThat(refund(owner, counter).status()).isEqualTo(200);
        assertThat(refund(owner, counter).status()).isEqualTo(200);
        assertThat(OwnerSql.count("select count(*) from order_event where order_id = ? and status = 'REFUNDED'", id(counter))).isEqualTo(1);
    }

    @Test
    void lostGatewayResponseIsRecognised() {
        var o = paidOnlineOrder(t, st, st.seat(1));
        gateway.loseRefundResponseOnce();
        var r = refund(owner, o);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("order").path("status").asString()).isEqualTo("REFUNDED");
        assertThat(gateway.refundCalls()).hasSize(1);
    }

    /** Cổng chậm hay treo thì suất vẫn bán được: lúc gọi cổng mọi thay đổi đã ghi xong, không khóa nào còn giữ. */
    @Test
    void gatewayIsCalledOutsideTransaction() {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var during = new AtomicReference<String>();
        gateway.duringNextRefund(() -> {
            try {
                OwnerSql.single("select version from showtime_state where showtime_id = ? for update nowait", st.showtimeId());
                OwnerSql.single("select id from orders where id = ? for update nowait", id(o));
                during.set(orderStatus(o) + "/" + holdOnline(t, st, st.seat(1)).status());
            } catch (RuntimeException e) {
                during.set(String.valueOf(e.getCause()));
            }
        });
        assertThat(refund(owner, o).body().path("order").path("status").asString()).isEqualTo("REFUNDED");
        assertThat(during.get()).isEqualTo("REFUND_PENDING/201");
        assertThat(seat(1)).isEqualTo("HELD");
    }

    @Test
    void refundedSeatSellsAgain() {
        var online = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var counter = sellAtCounter(st.seat(3));
        assertThat(refund(owner, online).status()).isEqualTo(200);
        assertThat(refund(owner, counter).status()).isEqualTo(200);
        var again = paidOnlineOrder(t, st, st.seat(3), st.seat(1));
        assertThat(again.text("status")).isEqualTo("PAID");
        assertThat(sellAtCounter(st.seat(2)).text("status")).isEqualTo("PAID");
        assertThat(checkin(t, online.text("qr"), null).text("result")).isEqualTo("VOID");
        assertThat(checkin(t, counter.text("qr"), null).text("result")).isEqualTo("VOID");
        assertThat(checkin(t, again.text("qr"), null).text("result")).isEqualTo("VALID");
        // Bấm hủy lại đơn cũ không đụng ghế đã bán cho người khác.
        assertThat(refund(owner, online).status()).isEqualTo(200);
        for (int n = 1; n <= 3; n++) {
            assertThat(seat(n)).isEqualTo("SOLD");
        }
    }

    /** Hai đơn đã trả tiền chung một lượt giữ (đơn đầu trả muộn): hủy đơn này không nhả ghế của đơn kia. */
    @Test
    void onlySeatsOfThisOrderAreFreed() {
        var h = holdOnline(t, st, st.seat(1));
        var first = createOrder(t, h);
        webhook(t, first, "FAILED");
        removeSeat(t, h, st.seat(1));
        addSeats(t, h, st.seat(2), st.seat(3));
        var second = createOrder(t, h);
        webhook(t, second, "SUCCESS");
        webhook(t, first, "SUCCESS");
        assertThat(orderStatus(first)).isEqualTo("PAID");
        assertThat(refund(owner, first).status()).isEqualTo(200);
        assertThat(seat(1)).isEqualTo("AVAILABLE");
        assertThat(seat(2)).isEqualTo("SOLD");
        assertThat(seat(3)).isEqualTo("SOLD");

        // Ghế mang lượt giữ khác thì để nguyên, kể cả khi nằm trong đơn.
        OwnerSql.update("update seat_inventory set hold_id = ? where showtime_id = ? and seat_id = ?", UUID.randomUUID(), st.showtimeId(), st.seat(3));
        assertThat(refund(owner, second).status()).isEqualTo(200);
        assertThat(seat(2)).isEqualTo("AVAILABLE");
        assertThat(seat(3)).isEqualTo("SOLD");
    }

    @Test
    void lateSuccessWebhookAfterRefundIsStale() {
        var done = paidOnlineOrder(t, st, st.seat(1));
        var stuck = paidOnlineOrder(t, st, st.seat(2));
        assertThat(refund(owner, done).status()).isEqualTo(200);
        gateway.down(true);
        assertThat(refund(owner, stuck).status()).isEqualTo(200);
        gateway.refundCalls().clear();
        for (var o : List.of(done, stuck)) {
            String status = orderStatus(o);
            for (String late : List.of("SUCCESS", "FAILED", "CANCELLED", "REFUNDED")) {
                var r = webhook(t, o, late);
                assertThat(r.status()).isEqualTo(200);
                assertThat(r.text("result")).as(late).isEqualTo("STALE");
            }
            assertThat(orderStatus(o)).isEqualTo(status);
            assertThat(OwnerSql.count("select count(*) from ticket where order_id = ?", id(o))).isEqualTo(1);
            assertThat(tickets(o, "VOID")).isEqualTo(1);
        }
        assertThat(orderStatus(stuck)).isEqualTo("REFUND_PENDING");
        assertThat(seat(1)).isEqualTo("AVAILABLE");
        assertThat(seat(2)).isEqualTo("AVAILABLE");
        assertThat(gateway.refundCalls()).isEmpty();
    }

    @Test
    void cashierAndOtherCinemaForbidden() {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var elsewhere = openShowtime(t, 3);
        String noRole = TestJwt.issue(UUID.randomUUID(), t.id(), List.of(), List.of());
        for (String jwt : List.of(staffJwt(t, "CASHIER"), staffJwt(t, "CASHIER", st.cinemaId()), staffJwt(t, "TICKET_CHECKER"), noRole,
                staffJwt(t, "CINEMA_MANAGER", elsewhere.cinemaId()), TestJwt.platformAdmin())) {
            assertRejected(refund(jwt, o), 403, "FORBIDDEN");
        }
        assertThat(http.post(ORDERS + o.text("id") + "/refund", Map.of("reason", REASON), t.header()).status()).isEqualTo(401);
        assertRejected(refund(staffJwt(tenant(), "TENANT_OWNER"), o), 404, "NOT_FOUND");
        assertRejected(http.post(ORDERS + UUID.randomUUID() + "/refund", Map.of("reason", REASON), TestHttp.bearer(owner)), 404, "NOT_FOUND");
        assertUntouched(o, 1, 2);
        String manager = staffJwt(t, "CINEMA_MANAGER", elsewhere.cinemaId(), st.cinemaId());
        assertThat(refund(manager, o).status()).isEqualTo(200);
    }

    @Test
    void reasonRequired() {
        var o = paidOnlineOrder(t, st, st.seat(1));
        for (String reason : List.of("", "   ", "ab", "  ab  ", "\u00a0ab\u00a0\n", "x".repeat(201))) {
            var r = refund(owner, o, reason);
            assertRejected(r, 400, "VALIDATION_FAILED");
            assertThat(r.body().path("details").path("fields").has("reason")).isTrue();
        }
        var missing = http.post(ORDERS + o.text("id") + "/refund", Map.of(), TestHttp.bearer(owner));
        assertRejected(missing, 400, "VALIDATION_FAILED");
        assertThat(missing.body().path("details").path("fields").has("reason")).isTrue();
        assertRejected(http.post(ORDERS + o.text("id") + "/refund", null, TestHttp.bearer(owner)), 400, "VALIDATION_FAILED");
        assertUntouched(o, 1);

        // Đủ 3 và đủ 200 ký tự thì nhận; ký tự điều khiển (Postgres không lưu được \u0000) thành khoảng trắng.
        assertThat(notes(refund(owner, o, " abc "))).contains("REFUND_PENDING: Lâm Hà · abc");
        assertThat(refund(owner, paidOnlineOrder(t, st, st.seat(2)), "x".repeat(200)).status()).isEqualTo(200);
        var odd = refund(owner, paidOnlineOrder(t, st, st.seat(3)), "Khách\u0000đổi\n\n suất");
        assertThat(odd.status()).isEqualTo(200);
        assertThat(notes(odd)).contains("REFUND_PENDING: Lâm Hà · Khách đổi suất");
    }

    @Test
    void unpaidOrderIs409() {
        var h = holdOnline(t, st, st.seat(1));
        var o = createOrder(t, h);
        assertRejected(refund(owner, o), 409, "ORDER_NOT_PAID");
        assertThat(seat(1)).isEqualTo("PENDING_PAYMENT");
        // REFUNDED mà chưa từng có vé (paid_at trống) là đơn không giữ được ghế, hệ thống tự hoàn.
        for (String status : List.of("EXPIRED", "CANCELLED", "PAID_NO_SEAT", "REFUNDED")) {
            OwnerSql.update("update orders set status = ? where id = ?", status, id(o));
            assertRejected(refund(owner, o), 409, "ORDER_NOT_PAID");
            assertThat(orderStatus(o)).isEqualTo(status);
        }
        assertThat(gateway.refundCalls()).isEmpty();
    }

    @Test
    void freedSeatsArePublished() throws Exception {
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        long version = OwnerSql.count("select version from showtime_state where showtime_id = ?", st.showtimeId());
        try (var seats = new RedisSubscriber(redis, "seat:" + st.showtimeId())) {
            assertThat(refund(owner, o).status()).isEqualTo(200);
            var msg = seats.next(5);
            assertThat(msg).isNotNull();
            assertThat(msg.path("version").asLong()).isEqualTo(version + 1);
            assertThat(msg.path("changes").size()).isEqualTo(2);
            msg.path("changes").forEach(c -> {
                assertThat(c.path("status").asString()).isEqualTo("AVAILABLE");
                assertThat(c.path("heldBy").isNull()).isTrue();
            });
            assertThat(refund(owner, o).status()).isEqualTo(200);
            assertThat(seats.next(1)).isNull();
        }
    }

    /** Suất ngừng bán online, quá giờ bán: vẫn hủy đơn được; hủy hết đơn thì hủy được cả suất. */
    @Test
    void closedShowtimeStillRefundsThenCanBeCancelled() {
        Instant startsAt = clock.instant().plusSeconds(3600);
        st = openShowtime(t, 10, 0, startsAt);
        String cancel = "/internal/showtimes/" + st.showtimeId() + "/cancel";
        var online = paidOnlineOrder(t, st, st.seat(1));
        var counter = sellAtCounter(st.seat(2));
        http.post("/internal/showtimes/online-sales", Map.of("tenantId", t.id(), "showtimeIds", List.of(st.showtimeId()), "enabled", false), internal());
        assertThat(refund(owner, online).status()).isEqualTo(200);
        assertThat(seat(1)).isEqualTo("AVAILABLE");
        assertRejected(http.post(cancel, null, internal()), 409, "HAS_TICKETS");
        clock.setInstant(startsAt.plusSeconds(16 * 60));
        assertThat(refund(owner, counter).status()).isEqualTo(200);
        assertThat(seat(2)).isEqualTo("AVAILABLE");
        assertRejected(holdOnline(t, st, st.seat(1)), 409, "SALES_CLOSED");
        assertThat(http.post(cancel, null, internal()).status()).isEqualTo(204);
    }

    /** Tên nhân viên và lý do chỉ nằm trong lịch sử đơn của trang quản trị. */
    @Test
    void customerSeesRefundButNotStaffNote() {
        var h = holdOnline(t, st, st.seat(1));
        var created = createOrder(t, h);
        webhook(t, created, "SUCCESS");
        gateway.down(true);
        assertThat(refund(owner, created, "Lý do nội bộ").status()).isEqualTo(200);
        var pending = getOrder(t, h, created.text("id"));
        assertThat(pending.text("status")).isEqualTo("REFUND_PENDING");
        assertThat(pending.body().path("qr").isNull()).isTrue();
        assertThat(pending.body().path("refundedAt").isNull()).isTrue();
        assertThat(pending.text("paidAt")).isNotBlank();
        assertThat(pending.body().path("tickets").get(0).path("status").asString()).isEqualTo("VOID");
        assertThat(pending.body().path("tickets").get(0).path("qr").isNull()).isTrue();
        var lookup = http.post("/api/v1/booking/tickets/lookup", Map.of("code", created.text("code"), "phone", "0901234567"), t.header());
        assertThat(lookup.body()).isEqualTo(pending.body());
        assertThat(pending.body().toString()).doesNotContain("Lâm Hà", "Lý do nội bộ", "events", "note");
    }
}
