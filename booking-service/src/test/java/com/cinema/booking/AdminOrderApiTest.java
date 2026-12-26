package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.time.CinemaTime;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestJwt;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class AdminOrderApiTest extends BookingTestBase {

    private static final String ORDERS = "/api/v1/booking/admin/orders";

    private TestResponse orders(String jwt, String query) {
        return http.get(ORDERS + "?" + query, TestHttp.bearer(jwt));
    }

    private static List<String> ids(TestResponse page) {
        assertThat(page.status()).as(page.body().toString()).isEqualTo(200);
        List<String> ids = new ArrayList<>();
        page.body().path("items").forEach(i -> ids.add(i.path("id").asString()));
        return ids;
    }

    /** Đúng các đơn này, và total, tickets khớp. */
    private static void assertPage(TestResponse page, long tickets, TestResponse... expected) {
        assertThat(ids(page)).containsExactlyInAnyOrderElementsOf(List.of(expected).stream().map(o -> o.text("id")).toList());
        assertThat(page.body().path("total").asLong(-1)).isEqualTo(expected.length);
        assertThat(page.body().path("tickets").asLong(-1)).isEqualTo(tickets);
    }

    private static void assertBadRequest(TestResponse r) {
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.text("code")).isEqualTo("VALIDATION_FAILED");
    }

    private static void assertForbidden(TestResponse r) {
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.text("code")).isEqualTo("FORBIDDEN");
    }

    private TestResponse sell(TenantRef t, UUID cashier, Opened st, UUID... seats) {
        return counterOrder(t, cashier, holdAsCashier(t, cashier, st, seats), "CASH");
    }

    private static UUID id(TestResponse order) {
        return UUID.fromString(order.text("id"));
    }

    /** Hủy đơn thẳng trong DB: {@code paidAt} null là đơn không giữ được ghế. */
    private static void refunded(TestResponse order, Instant paidAt) {
        OwnerSql.update("update orders set status = 'REFUNDED', paid_at = ?::timestamptz where id = ?", paidAt, id(order));
        OwnerSql.update("update ticket set status = 'VOID' where order_id = ?", id(order));
    }

    private static void code(TestResponse order, String code) {
        OwnerSql.update("update orders set code = ? where id = ?", code, id(order));
    }

    @Test
    void filterByCinema() {
        var t = tenant();
        var st1 = openShowtime(t, 3);
        var st2 = openShowtime(t, 3);
        var st3 = openShowtime(t, 3);
        var o1 = paidOnlineOrder(t, st1, st1.seat(1), st1.seat(2));
        var o2 = paidOnlineOrder(t, st2, st2.seat(1));
        var o3 = paidOnlineOrder(t, st3, st3.seat(1));
        String owner = staffJwt(t, "TENANT_OWNER");
        assertPage(orders(owner, "cinemaId=" + st1.cinemaId()), 2, o1);
        assertPage(orders(owner, "cinemaId=" + st2.cinemaId()), 1, o2);
        assertPage(orders(owner, ""), 4, o1, o2, o3);
        assertPage(orders(owner, "cinemaId=" + UUID.randomUUID()), 0);

        String manager = staffJwt(t, "CINEMA_MANAGER", st1.cinemaId(), st2.cinemaId());
        assertPage(orders(manager, "cinemaId=" + st2.cinemaId()), 1, o2);
        assertPage(orders(manager, ""), 3, o1, o2);
        assertForbidden(orders(manager, "cinemaId=" + st3.cinemaId()));
        assertForbidden(orders(manager, "cinemaId=" + st3.cinemaId() + "&q=" + o3.text("code")));
        assertPage(orders(manager, "q=" + o3.text("code")), 0);
        assertBadRequest(orders(owner, "cinemaId=abc"));
    }

    @Test
    void otherTenantSeesNothing() {
        var t = tenant();
        var st = openShowtime(t, 3);
        var mine = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var other = tenant();
        var otherSt = openShowtime(other, 3);
        var theirs = paidOnlineOrder(other, otherSt, otherSt.seat(1));
        code(mine, "ABCD2345");
        code(theirs, "ABCD2345");
        String owner = staffJwt(other, "TENANT_OWNER");
        assertPage(orders(owner, "q=ABCD2345"), 1, theirs);
        assertPage(orders(owner, "q=0901234567"), 1, theirs);
        assertPage(orders(owner, "cinemaId=" + st.cinemaId()), 0);
    }

    @Test
    void statusTakesSeveralValues() {
        var t = tenant();
        var st = openShowtime(t, 6);
        var paid = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var refunded = paidOnlineOrder(t, st, st.seat(3));
        refunded(refunded, clock.instant());
        var pending = createOrder(t, holdOnline(t, st, st.seat(4)));
        String owner = staffJwt(t, "TENANT_OWNER");
        assertPage(orders(owner, "status=PAID"), 2, paid);
        assertPage(orders(owner, "status=PAID,REFUNDED"), 2, paid, refunded);
        assertPage(orders(owner, "status=PENDING_PAYMENT,REFUNDED"), 0, pending, refunded);
        assertPage(orders(owner, "status= PAID , REFUNDED,PAID"), 2, paid, refunded);
        assertPage(orders(owner, "status=PAID&status=REFUNDED"), 2, paid, refunded);
        assertPage(orders(owner, "status="), 2, paid, refunded, pending);
    }

    @Test
    void unknownStatusIs400() {
        String owner = staffJwt(tenant(), "TENANT_OWNER");
        for (String status : List.of("LA", "PAID,LA", "paid", "PAID,", ",")) {
            assertBadRequest(orders(owner, "status=" + status));
        }
        assertBadRequest(orders(owner, "noSeat=la"));
    }

    @Test
    void noSeatSplitsRefundedOrders() {
        var t = tenant();
        var st = openShowtime(t, 6);
        var paid = paidOnlineOrder(t, st, st.seat(1));
        var noSeat = paidOnlineOrder(t, st, st.seat(2));
        refunded(noSeat, null);
        OwnerSql.update("update orders set status = 'PAID_NO_SEAT' where id = ?", id(noSeat));
        var noSeatRefunded = paidOnlineOrder(t, st, st.seat(3));
        refunded(noSeatRefunded, null);
        var staffRefunded = paidOnlineOrder(t, st, st.seat(4), st.seat(5));
        refunded(staffRefunded, clock.instant());
        String owner = staffJwt(t, "TENANT_OWNER");
        assertPage(orders(owner, "noSeat=true"), 0, noSeat, noSeatRefunded);
        assertPage(orders(owner, "noSeat=false"), 1, paid, staffRefunded);
        assertPage(orders(owner, "status=REFUNDED"), 0, noSeatRefunded, staffRefunded);
        assertPage(orders(owner, "status=REFUNDED&noSeat=true"), 0, noSeatRefunded);
        assertPage(orders(owner, "status=REFUNDED&noSeat=false"), 0, staffRefunded);
        assertPage(orders(owner, "status=PAID,PAID_NO_SEAT&noSeat=true"), 0, noSeat);
        assertPage(orders(owner, "status=PAID&noSeat=true"), 0);
    }

    @Test
    void ticketsCountWholeFilterNotPage() {
        var t = tenant();
        var st = openShowtime(t, 9);
        var two = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        paidOnlineOrder(t, st, st.seat(3), st.seat(4));
        paidOnlineOrder(t, st, st.seat(5));
        String owner = staffJwt(t, "TENANT_OWNER");
        var page = orders(owner, "size=1");
        assertThat(ids(page)).hasSize(1);
        assertThat(page.body().path("total").asLong()).isEqualTo(3);
        assertThat(page.body().path("tickets").asLong()).isEqualTo(5);

        // Đơn chưa trả có ghế nhưng chưa có vé.
        createOrder(t, holdOnline(t, st, st.seat(6), st.seat(7)));
        OwnerSql.update("update ticket set status = 'VOID' where order_id = ? and seat_id = ?", id(two), st.seat(1));
        OwnerSql.update("update ticket set status = 'USED', used_at = now() where order_id = ? and seat_id = ?", id(two), st.seat(2));
        for (String query : List.of("size=1", "size=1&page=2", "size=1&page=99")) {
            page = orders(owner, query);
            assertThat(ids(page)).as(query).hasSize(query.endsWith("99") ? 0 : 1);
            assertThat(page.body().path("total").asLong()).as(query).isEqualTo(4);
            assertThat(page.body().path("tickets").asLong()).as(query).isEqualTo(4);
        }
    }

    @Test
    void ordersCreatedAtSameMomentKeepPageOrder() {
        var t = tenant();
        var st = openShowtime(t, 9);
        List<String> expected = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            expected.add(paidOnlineOrder(t, st, st.seat(i)).text("id"));
        }
        OwnerSql.update("update orders set created_at = ? where showtime_id = ?", clock.instant(), st.showtimeId());
        expected.sort(null);
        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            seen.addAll(ids(orders(staffJwt(t, "TENANT_OWNER"), "size=2&page=" + page)));
        }
        assertThat(seen).isEqualTo(expected);
    }

    /** Đơn đổi trạng thái giữa lúc đếm và lúc nạp danh sách: cả trang vẫn là một thời điểm. */
    @Test
    void totalsMatchItemsWhileOrdersChange() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 6);
        paidOnlineOrder(t, st, st.seat(1));
        var flip = paidOnlineOrder(t, st, st.seat(2), st.seat(3));
        String owner = staffJwt(t, "TENANT_OWNER");
        var stop = new AtomicBoolean();
        Thread writer = Thread.ofVirtual().start(() -> {
            while (!stop.get()) {
                OwnerSql.update("update orders set status = case status when 'PAID' then 'EXPIRED' else 'PAID' end where id = ?", id(flip));
            }
        });
        try {
            for (int i = 0; i < 150; i++) {
                var body = orders(owner, "status=PAID").body();
                long tickets = 0;
                for (var item : body.path("items")) {
                    assertThat(item.path("status").asString()).isEqualTo("PAID");
                    tickets += item.path("tickets").size();
                }
                assertThat(body.path("items").size()).isEqualTo(body.path("total").asInt());
                assertThat(body.path("tickets").asLong()).isEqualTo(tickets);
            }
        } finally {
            stop.set(true);
            writer.join();
        }
    }

    @Test
    void searchByTicketCodeAndSpacedPhone() {
        var t = tenant();
        var st = openShowtime(t, 6);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        code(o, "ABCD2345");
        var h = holdOnline(t, st, st.seat(3));
        var other = createOrderWith(t, h, Map.of("phone", "0912345678"));
        webhook(t, other, "SUCCESS");
        code(other, "WXYZ6789");
        String owner = staffJwt(t, "TENANT_OWNER");
        for (String q : List.of("ABCD2345", " abcd 2345 ", "ABCD2345-1", "ABCD2345-2", "abcd2345 - 2", "ABCD2345–2",
                "0901234567", "090 123 4567", "+84901234567", "84 901.234.567", "(090) 123-4567", "09012345-67")) {
            assertPage(orders(owner, "q=" + q), 2, o);
        }
        assertPage(orders(owner, "q=wxyz6789"), 1, other);
        assertPage(orders(owner, "q=0912 345 678"), 1, other);
        // Mã vé vẫn ra đơn sau khi vé bị hủy.
        refunded(o, clock.instant());
        assertPage(orders(owner, "q=ABCD2345-2"), 0, o);
        // Tìm vẫn kèm các điều kiện khác.
        assertPage(orders(owner, "q=ABCD2345&status=PAID"), 0);
    }

    /** Không tìm một phần; không hiểu được thì rỗng, không rơi về mọi đơn hay đơn của mình. */
    @Test
    void searchNeverMatchesPartially() {
        var t = tenant();
        var st = openShowtime(t, 6);
        code(paidOnlineOrder(t, st, st.seat(1), st.seat(2)), "ABCD2345");
        UUID cashier = UUID.randomUUID();
        sell(t, cashier, st, st.seat(3));
        for (String jwt : List.of(staffJwt(t, "TENANT_OWNER"), cashierJwt(t, cashier))) {
            for (String q : List.of("ABCD", "ABCD234", "BCD2345", "ABCD2345X", "ABCD2345-", "ABCD2345-0", "ABCD2345-3", "ABCD2345-2-1", "ABCD23_5",
                    "ABCD%", "%", "0901", "090123456", "09012345678", "901234567", "Nguyễn Văn A", "a@example.com", "-", "\u200b")) {
                assertPage(orders(jwt, "q=" + q), 0);
            }
        }
    }

    @Test
    void cashierSeesOwnOrdersOnly() {
        var t = tenant();
        var st = openShowtime(t, 8);
        UUID cashier = UUID.randomUUID();
        UUID colleague = UUID.randomUUID();
        var mine = sell(t, cashier, st, st.seat(1), st.seat(2));
        var theirs = sell(t, colleague, st, st.seat(3));
        var online = paidOnlineOrder(t, st, st.seat(4));
        String jwt = cashierJwt(t, cashier);
        for (String query : List.of("", "q=", "q=   ", "cinemaId=" + st.cinemaId(), "showtimeId=" + st.showtimeId(), "status=PAID",
                "noSeat=false", "channel=COUNTER")) {
            assertPage(orders(jwt, query), 2, mine);
        }
        assertPage(orders(jwt, "channel=ONLINE"), 0);
        assertPage(orders(cashierJwt(t, UUID.randomUUID()), ""), 0);
        assertPage(orders(cashierJwt(t, colleague), ""), 1, theirs);

        assertPage(orders(staffJwt(t, "TENANT_OWNER"), ""), 4, mine, theirs, online);
        assertPage(orders(staffJwt(t, "CINEMA_MANAGER", st.cinemaId()), ""), 4, mine, theirs, online);
        // Kiêm thu ngân thì vẫn có quyền của quản lý.
        String both = TestJwt.issue(cashier, t.id(), List.of("CASHIER", "CINEMA_MANAGER"), List.of(st.cinemaId()));
        assertPage(orders(both, ""), 4, mine, theirs, online);
        // Kiêm soát vé thì vẫn là thu ngân.
        String checker = TestJwt.issue(cashier, t.id(), List.of("TICKET_CHECKER", "CASHIER"), List.of());
        assertPage(orders(checker, ""), 2, mine);
        assertForbidden(orders(staffJwt(t, "TICKET_CHECKER"), ""));
    }

    @Test
    void cashierFindsOnlineOrderByExactCode() {
        var t = tenant();
        var st = openShowtime(t, 6);
        var elsewhere = openShowtime(t, 6);
        UUID cashier = UUID.randomUUID();
        sell(t, cashier, st, st.seat(1));
        var online = paidOnlineOrder(t, st, st.seat(2), st.seat(3));
        var theirs = sell(t, UUID.randomUUID(), st, st.seat(4));
        var far = paidOnlineOrder(t, elsewhere, elsewhere.seat(1));
        String jwt = TestJwt.issue(cashier, t.id(), List.of("CASHIER"), List.of(st.cinemaId()));
        assertPage(orders(jwt, "q=" + online.text("code")), 2, online);
        assertPage(orders(jwt, "q=" + online.text("code") + "-2"), 2, online);
        assertPage(orders(jwt, "q=" + theirs.text("code")), 1, theirs);
        // Đơn ở cụm khác cùng số điện thoại không hiện.
        assertPage(orders(jwt, "q=0901234567"), 2, online);
        assertPage(orders(jwt, "q=" + far.text("code")), 0);
        assertForbidden(orders(jwt, "cinemaId=" + elsewhere.cinemaId()));

        // Mở thẳng bằng id: đơn bất kỳ trong cụm của mình.
        assertThat(http.get(ORDERS + "/" + theirs.text("id"), TestHttp.bearer(jwt)).status()).isEqualTo(200);
        assertForbidden(http.get(ORDERS + "/" + far.text("id"), TestHttp.bearer(jwt)));
    }

    /** Người chưa đổi mật khẩu tạm có token nhưng không có vai trò. */
    @Test
    void tokenWithoutRolesIs403() {
        var t = tenant();
        var st = openShowtime(t, 3);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var h = holdOnline(t, st, st.seat(2));
        var auth = TestHttp.bearer(TestJwt.issue(UUID.randomUUID(), t.id(), List.of(), List.of()));
        String today = CinemaTime.businessDate(clock.instant()).toString();
        for (String path : List.of("admin/orders", "admin/orders?q=" + o.text("code"), "admin/orders/" + o.text("id"),
                "admin/reports/summary?cinemaId=" + st.cinemaId() + "&date=" + today, "checkin/stats?showtimeId=" + st.showtimeId())) {
            assertForbidden(http.get("/api/v1/booking/" + path, auth));
        }
        assertForbidden(http.post("/api/v1/booking/checkin", Map.of("code", o.text("code")), auth));
        assertForbidden(http.post("/api/v1/booking/counter/orders", Map.of("holdId", h.text("holdId"), "paymentMethod", "CASH"), auth));
        assertForbidden(http.post("/api/v1/booking/holds", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(st.seat(3))), auth));
        assertThat(statusOf(st.showtimeId(), st.seat(3))).isEqualTo("AVAILABLE");
    }
}
