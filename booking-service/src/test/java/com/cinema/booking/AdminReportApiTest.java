package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.time.CinemaTime;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AdminReportApiTest extends BookingTestBase {

    @Test
    void summarySplitsOnlineAndCounter() {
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

    @Test
    void internalTicketStatsCountsPerTenant() {
        var t = tenant();
        var st = openShowtime(t, 3);
        paidOnlineOrder(t, st, st.seat(1), st.seat(2));
        var r = http.get("/internal/stats/tickets?from=" + clock.instant().minusSeconds(3600), internal());
        assertThat(r.body().path(t.id().toString()).asLong()).isEqualTo(2L);
    }
}
