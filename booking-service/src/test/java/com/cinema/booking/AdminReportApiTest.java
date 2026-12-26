package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.time.CinemaTime;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AdminReportApiTest extends BookingTestBase {

    private TestResponse summary(TenantRef t, Opened st, String date) {
        return http.get("/api/v1/booking/admin/reports/summary?cinemaId=" + st.cinemaId() + "&date=" + date,
                TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
    }

    private TestResponse revenue7d(TenantRef t, Opened st) {
        return http.get("/api/v1/booking/admin/reports/revenue-7d?cinemaId=" + st.cinemaId(), TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
    }

    /** Mỗi lần mở bán sinh một cụm mới: gộp về cụm của {@code to}, làm trước khi đặt đơn. */
    private static void sameCinema(Opened to, Opened... others) {
        for (var o : others) {
            OwnerSql.update("update showtime_state set cinema_id = ? where showtime_id = ?", to.cinemaId(), o.showtimeId());
        }
    }

    private void paidAt(TestResponse order, String instant) {
        OwnerSql.update("update orders set paid_at = ? where id = ?", Instant.parse(instant), UUID.fromString(order.text("id")));
    }

    @Test
    void summarySplitsOnlineAndCounter() {
        clock.setInstant(Instant.parse("2030-12-12T05:00:00Z"));
        var t = tenant();
        var st = openShowtime(t, 6, 0, clock.instant().plusSeconds(3600));
        paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        UUID cashier = UUID.randomUUID();
        counterOrder(t, cashier, holdAsCashier(t, cashier, st, st.seat(3)), "CASH");
        holdOnline(t, st, st.seat(4));
        String today = CinemaTime.businessDate(clock.instant()).toString();
        var s = http.get("/api/v1/booking/admin/reports/summary?cinemaId=" + st.cinemaId() + "&date=" + today,
                TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
        assertThat(s.status()).isEqualTo(200);
        assertThat(s.body().path("ticketsOnline").asLong()).isEqualTo(2L);
        assertThat(s.body().path("ticketsCounter").asLong()).isEqualTo(1L);
        assertThat(s.body().path("revenue").asLong()).isEqualTo(75_000L + 95_000L + 75_000L);
        var show = s.body().path("showtimes").get(0);
        assertThat(show.path("sold").asLong()).isEqualTo(3L);
        assertThat(show.path("held").asLong()).isEqualTo(1L);
        assertThat(show.path("total").asLong()).isEqualTo(6L);
    }

    @Test
    void revenueUsesVietnamBusinessDate() {
        var t = tenant();
        var st = openShowtime(t, 3);
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        OwnerSql.update("update orders set paid_at = ? where id = ?", Instant.parse("2030-12-12T17:30:00Z"), UUID.fromString(o.text("id")));
        clock.setInstant(Instant.parse("2030-12-14T05:00:00Z"));
        var r = http.get("/api/v1/booking/admin/reports/revenue-7d?cinemaId=" + st.cinemaId(), TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
        assertThat(r.body().size()).isEqualTo(7);
        long on13 = 0;
        long on12 = 0;
        for (var d : r.body()) {
            if (d.path("date").asString().equals("2030-12-13")) {
                on13 = d.path("revenue").asLong();
            }
            if (d.path("date").asString().equals("2030-12-12")) {
                on12 = d.path("revenue").asLong();
            }
        }
        assertThat(on13).isEqualTo(170_000L);
        assertThat(on12).isZero();
    }

    @Test
    void ordersListMatchesDetailForEachOrder() {
        var t = tenant();
        var st1 = openShowtime(t, 3);
        var st2 = openShowtime(t, 3);
        var ids = new java.util.ArrayList<String>();
        ids.add(paidOnlineOrder(t, st1, st1.seat(1)).text("id"));
        clock.advance(1, java.time.temporal.ChronoUnit.SECONDS);
        ids.add(paidOnlineOrder(t, st2, st2.seat(1), st2.seat(2)).text("id"));
        clock.advance(1, java.time.temporal.ChronoUnit.SECONDS);
        ids.add(paidOnlineOrder(t, st1, st1.seat(2)).text("id"));
        var owner = TestHttp.bearer(staffJwt(t, "TENANT_OWNER"));
        var r = http.get("/api/v1/booking/admin/orders", owner);
        assertThat(r.body().path("total").asLong()).isEqualTo(3L);
        var items = r.body().path("items");
        assertThat(items.size()).isEqualTo(3);
        for (int i = 0; i < 3; i++) {
            assertThat(items.get(i).path("id").asString()).isEqualTo(ids.get(2 - i));
            var detail = http.get("/api/v1/booking/admin/orders/" + ids.get(2 - i), owner).body().path("order");
            assertThat(items.get(i)).isEqualTo(detail);
        }
    }

    @Test
    void managerScopedToOwnCinema() {
        var t = tenant();
        var st1 = openShowtime(t, 3);
        var st2 = openShowtime(t, 3);
        paidOnlineOrder(t, st1, st1.seat(1));
        paidOnlineOrder(t, st2, st2.seat(1));
        var r = http.get("/api/v1/booking/admin/orders", TestHttp.bearer(staffJwt(t, "CINEMA_MANAGER", st2.cinemaId())));
        assertThat(r.body().path("total").asLong()).isEqualTo(1L);
        r.body().path("items").forEach(i -> assertThat(i.path("cinemaId").asString()).isEqualTo(st2.cinemaId().toString()));
    }

    @Test
    void ordersSearchByCodeAndDetailHasEvents() {
        var t = tenant();
        var st = openShowtime(t, 3);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var list = http.get("/api/v1/booking/admin/orders?q=" + o.text("code"), TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
        assertThat(list.body().path("total").asLong()).isEqualTo(1L);
        var detail = http.get("/api/v1/booking/admin/orders/" + o.text("id"), TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
        assertThat(detail.body().path("events").size()).isGreaterThanOrEqualTo(2);
        assertThat(detail.body().path("order").path("code").asString()).isEqualTo(o.text("code"));
    }

    /** Trang nền tảng và Tổng quan của rạp phải ra cùng một số cho cùng những đơn này. */
    @Test
    void platformStatsMatchReports() {
        String from = "2030-12-05T17:00:00Z";
        String to = "2030-12-12T17:00:00Z";
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        String stats = "/internal/stats/platform?from=" + from + "&previousFrom=" + from + "&previousTo=" + to + "&since=" + to;
        long previousBefore = http.get(stats, internal()).body().path("previousTickets").asLong();
        var t = tenant();
        var a = openShowtime(t, 8, 0, Instant.parse("2030-12-14T14:00:00Z"));
        var b = openShowtime(t, 8, 0, Instant.parse("2030-12-14T14:00:00Z"));
        paidOnlineOrder(t, a, a.seat(1), a.seat(2));
        paidAt(paidOnlineOrder(t, a, a.seat(3)), "2030-12-08T05:00:00Z");
        paidAt(paidOnlineOrder(t, a, a.seat(4)), "2030-12-05T16:59:59Z");
        UUID cashier = UUID.randomUUID();
        counterOrder(t, cashier, holdAsCashier(t, cashier, b, b.seat(1), b.seat(2)), "CASH");
        var cancelledCounter = counterOrder(t, cashier, holdAsCashier(t, cashier, b, b.seat(3)), "CASH");
        var refunded = paidOnlineOrder(t, b, b.seat(4), b.seat(5));
        var refunding = paidOnlineOrder(t, b, b.seat(6));
        for (var o : new TestResponse[] {cancelledCounter, refunded, refunding}) {
            gateway.down(o == refunding);
            http.post("/api/v1/booking/admin/orders/" + o.text("id") + "/refund", java.util.Map.of("reason", "Khách đổi suất"),
                    TestHttp.bearer(staffJwt(t, "TENANT_OWNER")));
        }
        gateway.down(false);
        var noSeatRefunded = paidWithoutSeat(t, a, a.seat(5));
        gateway.down(true);
        var noSeat = paidWithoutSeat(t, a, a.seat(6));
        gateway.down(false);
        for (var e : java.util.Map.of(cancelledCounter, "REFUNDED", refunded, "REFUNDED", refunding, "REFUND_PENDING",
                noSeatRefunded, "REFUNDED", noSeat, "PAID_NO_SEAT").entrySet()) {
            assertThat(OwnerSql.string("select status from orders where id = ?", UUID.fromString(e.getKey().text("id")))).isEqualTo(e.getValue());
        }

        long revenue = 0;
        long tickets = 0;
        long revenueByDay = 0;
        for (var st : new Opened[] {a, b}) {
            for (int day = 6; day <= 12; day++) {
                var s = summary(t, st, "2030-12-" + String.format("%02d", day)).body();
                revenue += s.path("revenue").asLong();
                tickets += s.path("ticketsOnline").asLong() + s.path("ticketsCounter").asLong();
            }
            for (var d : revenue7d(t, st).body()) {
                revenueByDay += d.path("revenue").asLong();
            }
        }
        var platform = http.get(stats, internal()).body();
        // Không để lại đơn nợ tiền cho lớp test khác.
        OwnerSql.update("update orders set status = 'REFUNDED' where status in ('REFUND_PENDING', 'PAID_NO_SEAT') and tenant_id = ?", t.id());

        assertThat(revenue).isEqualTo(170_000L + 75_000L + 170_000L).isEqualTo(revenueByDay);
        assertThat(tickets).isEqualTo(5L);
        var row = java.util.stream.StreamSupport.stream(platform.path("tenants").spliterator(), false)
                .filter(x -> x.path("tenantId").asString().equals(t.id().toString())).findFirst().orElseThrow();
        assertThat(row.path("revenue").asLong()).isEqualTo(revenue);
        assertThat(row.path("tickets").asLong()).isEqualTo(tickets);
        assertThat(platform.path("previousTickets").asLong() - previousBefore).isEqualTo(tickets);
    }

    /** Khách trả tiền xong thì ghế đã là của người khác. */
    private TestResponse paidWithoutSeat(TenantRef t, Opened st, UUID seat) {
        var o = createOrder(t, holdOnline(t, st, seat));
        OwnerSql.update("update seat_inventory set status = 'SOLD', hold_id = ? where showtime_id = ? and seat_id = ?", UUID.randomUUID(),
                st.showtimeId(), seat);
        webhook(t, o, "SUCCESS");
        return o;
    }

    @Test
    void summaryShowsStatusFormatAndRevenuePerShowtime() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        var a = openShowtime(t, 6, 0, Instant.parse("2030-12-12T10:30:00Z"));
        var b = openShowtime(t, 6, 0, Instant.parse("2030-12-12T13:00:00Z"));
        // 00:30 ngày 13 giờ VN, theo UTC vẫn là ngày 12.
        var c = openShowtime(t, 6, 0, Instant.parse("2030-12-12T17:30:00Z"));
        sameCinema(a, b, c);
        paidOnlineOrder(t, a, a.seat(1), a.seat(2));
        UUID cashier = UUID.randomUUID();
        counterOrder(t, cashier, holdAsCashier(t, cashier, b, b.seat(3)), "CASH");
        clock.setInstant(Instant.parse("2030-12-12T11:00:00Z"));
        var s = summary(t, a, "2030-12-12").body();
        var shows = s.path("showtimes");
        assertThat(shows.size()).isEqualTo(2);
        assertThat(shows.get(0).path("showtimeId").asString()).isEqualTo(a.showtimeId().toString());
        assertThat(shows.get(0).path("salesStatus").asString()).isEqualTo("CLOSED");
        assertThat(shows.get(0).path("revenue").asLong()).isEqualTo(170_000L);
        assertThat(shows.get(0).path("sold").asLong()).isEqualTo(2L);
        assertThat(shows.get(1).path("salesStatus").asString()).isEqualTo("ON_SALE");
        assertThat(shows.get(1).path("revenue").asLong()).isEqualTo(75_000L);
        for (var show : shows) {
            assertThat(show.path("format").asString()).isEqualTo("2D");
            assertThat(show.path("language").asString()).isEqualTo("SUB");
            assertThat(show.path("ageRating").asString()).isEqualTo("T13");
            assertThat(show.path("total").asLong()).isEqualTo(6L);
        }
        assertThat(s.path("onSale").asLong()).isEqualTo(1L);
        assertThat(s.path("onSaleNextDay").asLong()).isEqualTo(1L);
        assertThat(Instant.parse(s.path("asOf").asString())).isEqualTo(clock.instant());
    }

    @Test
    void summarySkipsCancelledShowtimes() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        var a = openShowtime(t, 6, 0, Instant.parse("2030-12-12T10:30:00Z"));
        var b = openShowtime(t, 6, 0, Instant.parse("2030-12-12T13:00:00Z"));
        sameCinema(a, b);
        OwnerSql.update("update showtime_state set sales_status = 'CANCELLED' where showtime_id = ?", b.showtimeId());
        var s = summary(t, a, "2030-12-12").body();
        assertThat(s.path("showtimes").size()).isEqualTo(1);
        assertThat(s.path("showtimes").get(0).path("showtimeId").asString()).isEqualTo(a.showtimeId().toString());
        assertThat(s.path("onSale").asLong()).isEqualTo(1L);
    }

    @Test
    void summaryComparesSameWeekdayUpToSameTime() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        // 7 ghế, 1 ghế khóa: còn 6 ghế bán được.
        var st = openShowtime(t, 7, 1, Instant.parse("2030-12-12T14:00:00Z"));
        var cancelled = openShowtime(t, 6, 0, Instant.parse("2030-12-12T15:00:00Z"));
        sameCinema(st, cancelled);
        OwnerSql.update("update showtime_state set sales_status = 'CANCELLED' where showtime_id = ?", cancelled.showtimeId());
        paidAt(paidOnlineOrder(t, st, st.seat(1), st.seat(2)), "2030-12-12T11:00:00Z");
        paidAt(paidOnlineOrder(t, st, st.seat(3)), "2030-12-12T13:00:00Z");
        clock.setInstant(Instant.parse("2030-12-19T12:00:00Z"));
        var p = summary(t, st, "2030-12-19").body().path("previous");
        assertThat(p.path("date").asString()).isEqualTo("2030-12-12");
        assertThat(p.path("revenue").asLong()).isEqualTo(170_000L);
        assertThat(p.path("soldSeats").asLong()).isEqualTo(2L);
        assertThat(p.path("totalSeats").asLong()).isEqualTo(6L);
        // Xem lại ngày đã qua: so với trọn ngày tuần trước.
        clock.setInstant(Instant.parse("2030-12-25T02:00:00Z"));
        p = summary(t, st, "2030-12-19").body().path("previous");
        assertThat(p.path("revenue").asLong()).isEqualTo(245_000L);
        assertThat(p.path("soldSeats").asLong()).isEqualTo(3L);
    }

    @Test
    void summaryCountsNoSeatOrders() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        var st = openShowtime(t, 6, 0, Instant.parse("2030-12-12T14:00:00Z"));
        var o = paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        UUID id = UUID.fromString(o.text("id"));
        // 00:30 ngày 12 giờ VN, theo UTC vẫn là ngày 11.
        OwnerSql.update("update orders set status = 'REFUNDED', paid_at = null, updated_at = ? where id = ?",
                Instant.parse("2030-12-11T17:30:00Z"), id);
        var n = summary(t, st, "2030-12-12").body().path("noSeat");
        assertThat(n.path("orders").asLong()).isEqualTo(1L);
        assertThat(n.path("pending").asLong()).isZero();
        assertThat(n.path("amount").asLong()).isEqualTo(170_000L);
        assertThat(n.path("pendingAmount").asLong()).isZero();
        assertThat(n.path("latestCode").asString()).isEqualTo(o.text("code"));

        OwnerSql.update("update orders set status = 'PAID_NO_SEAT' where id = ?", id);
        n = summary(t, st, "2030-12-12").body().path("noSeat");
        assertThat(n.path("orders").asLong()).isEqualTo(1L);
        assertThat(n.path("pending").asLong()).isEqualTo(1L);

        OwnerSql.update("update orders set status = 'REFUNDED', updated_at = ? where id = ?", Instant.parse("2030-12-11T16:59:59Z"), id);
        n = summary(t, st, "2030-12-12").body().path("noSeat");
        assertThat(n.path("orders").asLong()).isZero();
        assertThat(n.path("amount").asLong()).isZero();
        assertThat(n.has("latestCode")).isTrue();
        assertThat(n.path("latestCode").isNull()).isTrue();
    }

    /** Hoàn tiền kẹt qua đêm vẫn phải còn trong "Cần chú ý"; tiền đang hoàn tách khỏi tiền đã hoàn hôm nay. */
    @Test
    void pendingNoSeatOrderStaysUntilRefunded() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        var st = openShowtime(t, 6, 0, Instant.parse("2030-12-12T14:00:00Z"));
        var stuck = paidOnlineOrder(t, st, st.seat(1));
        var refunded = paidOnlineOrder(t, st, st.seat(2), st.seat(3));
        OwnerSql.update("update orders set status = 'PAID_NO_SEAT', paid_at = null, updated_at = ? where id = ?",
                Instant.parse("2030-12-11T14:00:00Z"), UUID.fromString(stuck.text("id")));
        OwnerSql.update("update orders set status = 'REFUNDED', paid_at = null, updated_at = ? where id = ?",
                Instant.parse("2030-12-12T09:00:00Z"), UUID.fromString(refunded.text("id")));

        var n = summary(t, st, "2030-12-12").body().path("noSeat");
        assertThat(n.path("orders").asLong()).isEqualTo(2L);
        assertThat(n.path("pending").asLong()).isEqualTo(1L);
        assertThat(n.path("amount").asLong()).isEqualTo(245_000L);
        assertThat(n.path("pendingAmount").asLong()).isEqualTo(75_000L);
        assertThat(n.path("latestCode").asString()).isEqualTo(stuck.text("code"));

        assertThat(summary(t, st, "2030-12-10").body().path("noSeat").path("orders").asLong()).isZero();
    }

    @Test
    void revenue7dSplitsChannels() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        var st = openShowtime(t, 6, 0, Instant.parse("2030-12-12T14:00:00Z"));
        paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        UUID cashier = UUID.randomUUID();
        counterOrder(t, cashier, holdAsCashier(t, cashier, st, st.seat(3)), "CASH");
        var days = revenue7d(t, st).body();
        assertThat(days.size()).isEqualTo(7);
        for (int i = 0; i < 6; i++) {
            assertThat(days.get(i).path("date").asString()).isEqualTo("2030-12-" + String.format("%02d", 6 + i));
            for (String field : new String[] {"online", "counter", "revenue"}) {
                assertThat(days.get(i).has(field)).as(field).isTrue();
                assertThat(days.get(i).path(field).asLong()).as(field).isZero();
            }
        }
        var today = days.get(6);
        assertThat(today.path("date").asString()).isEqualTo("2030-12-12");
        assertThat(today.path("online").asLong()).isEqualTo(170_000L);
        assertThat(today.path("counter").asLong()).isEqualTo(75_000L);
        assertThat(today.path("revenue").asLong()).isEqualTo(245_000L);
    }

    @Test
    void reportsForbiddenOutsideScope() {
        var t = tenant();
        var st = openShowtime(t, 3);
        String today = CinemaTime.businessDate(clock.instant()).toString();
        for (String jwt : new String[] {staffJwt(t, "CINEMA_MANAGER", UUID.randomUUID()), staffJwt(t, "CASHIER", st.cinemaId())}) {
            for (String path : new String[] {"summary?date=" + today + "&", "revenue-7d?"}) {
                var r = http.get("/api/v1/booking/admin/reports/" + path + "cinemaId=" + st.cinemaId(), TestHttp.bearer(jwt));
                assertThat(r.status()).isEqualTo(403);
                assertThat(r.text("code")).isEqualTo("FORBIDDEN");
            }
        }
    }

    @Test
    void reportsHideOtherTenants() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        var st = openShowtime(t, 6, 0, Instant.parse("2030-12-12T14:00:00Z"));
        paidOnlineOrder(t, st, st.seat(1));
        var noSeat = paidOnlineOrder(t, st, st.seat(2));
        OwnerSql.update("update orders set status = 'PAID_NO_SEAT' where id = ?", UUID.fromString(noSeat.text("id")));
        // Chủ rạp khác có quyền mọi cụm nên chỉ còn RLS chặn.
        var other = tenant();
        var s = summary(other, st, "2030-12-12").body();
        assertThat(s.path("revenue").asLong()).isZero();
        assertThat(s.path("showtimes").size()).isZero();
        assertThat(s.path("onSale").asLong()).isZero();
        assertThat(s.path("noSeat").path("orders").asLong()).isZero();
        clock.setInstant(Instant.parse("2030-12-19T12:00:00Z"));
        var p = summary(other, st, "2030-12-19").body().path("previous");
        assertThat(p.path("date").asString()).isEqualTo("2030-12-12");
        assertThat(p.path("revenue").asLong()).isZero();
        assertThat(p.path("soldSeats").asLong()).isZero();
        assertThat(p.path("totalSeats").asLong()).isZero();
        assertThat(revenue7d(other, st).body()).allSatisfy(d -> assertThat(d.path("revenue").asLong()).isZero());
    }

    /** Rạp hủy đơn: trừ khỏi ngày đã bán, và không lẫn vào "đơn không giữ được ghế". */
    @Test
    void staffRefundLeavesRevenueAndNoSeatCount() {
        clock.setInstant(Instant.parse("2030-12-12T10:00:00Z"));
        var t = tenant();
        var st = openShowtime(t, 6, 0, Instant.parse("2030-12-14T14:00:00Z"));
        paidOnlineOrder(t, st, st.seat(1));
        var online = paidOnlineOrder(t, st, st.seat(2), st.seat(3));
        UUID cashier = UUID.randomUUID();
        var counter = counterOrder(t, cashier, holdAsCashier(t, cashier, st, st.seat(4)), "CASH");
        var stuck = paidOnlineOrder(t, st, st.seat(5));
        assertThat(summary(t, st, "2030-12-12").body().path("revenue").asLong()).isEqualTo(395_000L);

        // Hủy vào hôm sau.
        clock.setInstant(Instant.parse("2030-12-13T10:00:00Z"));
        var owner = TestHttp.bearer(staffJwt(t, "TENANT_OWNER"));
        for (var o : new TestResponse[] {online, counter, stuck}) {
            gateway.down(o == stuck);
            var r = http.post("/api/v1/booking/admin/orders/" + o.text("id") + "/refund", java.util.Map.of("reason", "Khách đổi suất"), owner);
            assertThat(r.body().path("order").path("status").asString()).as(r.body().toString()).isEqualTo(o == stuck ? "REFUND_PENDING" : "REFUNDED");
        }

        var sold = summary(t, st, "2030-12-12").body();
        assertThat(sold.path("revenue").asLong()).isEqualTo(75_000L);
        assertThat(sold.path("ticketsOnline").asLong()).isEqualTo(1L);
        assertThat(sold.path("ticketsCounter").asLong()).isZero();
        assertThat(summary(t, st, "2030-12-13").body().path("revenue").asLong()).isZero();
        for (String day : new String[] {"2030-12-12", "2030-12-13"}) {
            var n = summary(t, st, day).body().path("noSeat");
            assertThat(n.path("orders").asLong()).as(day).isZero();
            assertThat(n.path("pending").asLong()).as(day).isZero();
            assertThat(n.path("amount").asLong()).as(day).isZero();
            assertThat(n.path("latestCode").isNull()).as(day).isTrue();
        }
        var show = summary(t, st, "2030-12-14").body().path("showtimes").get(0);
        assertThat(show.path("sold").asLong()).isEqualTo(1L);
        assertThat(show.path("available").asLong()).isEqualTo(5L);
        assertThat(show.path("revenue").asLong()).isEqualTo(75_000L);
        var days = revenue7d(t, st).body();
        assertThat(days.get(5).path("date").asString()).isEqualTo("2030-12-12");
        assertThat(days.get(5).path("online").asLong()).isEqualTo(75_000L);
        assertThat(days.get(5).path("counter").asLong()).isZero();
        assertThat(days.get(6).path("revenue").asLong()).isZero();
        clock.setInstant(Instant.parse("2030-12-21T15:00:00Z"));
        assertThat(summary(t, st, "2030-12-21").body().path("previous").path("soldSeats").asLong()).isEqualTo(1L);
        // Không để lại đơn chờ hoàn cho job đối soát ở lớp test khác (chung DB).
        OwnerSql.update("update orders set status = 'REFUNDED' where id = ?", UUID.fromString(stuck.text("id")));
    }
}
