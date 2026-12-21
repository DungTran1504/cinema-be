package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InternalSyncApiTest extends BookingTestBase {

    @Test
    void inventoryPutIsIdempotent() {
        var t = tenant();
        var st = openShowtime(t, 20);
        var again = http.put("/internal/showtimes/" + st.showtimeId() + "/inventory", lastInventoryBody, internal());
        assertThat(again.status()).isEqualTo(204);
        assertThat(OwnerSql.count("select count(*) from seat_inventory where showtime_id = ?", st.showtimeId())).isEqualTo(20L);
    }

    @Test
    void blockedSeatsStoredAsBlocked() {
        var t = tenant();
        var st = openShowtime(t, 20, 1, clock.instant().plusSeconds(86400));
        assertThat(statusOf(st.showtimeId(), st.seat(20))).isEqualTo("BLOCKED");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
    }

    @Test
    void cancelWithSoldSeatIs409() {
        var t = tenant();
        var st = openShowtime(t, 5);
        OwnerSql.update("update seat_inventory set status = 'SOLD' where showtime_id = ? and seat_id = ?", st.showtimeId(), st.seat(1));
        var r = http.post("/internal/showtimes/" + st.showtimeId() + "/cancel", null, internal());
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("HAS_TICKETS");
    }

    @Test
    void cancelWithoutTicketsMarksCancelled() {
        var t = tenant();
        var st = openShowtime(t, 5);
        assertThat(http.post("/internal/showtimes/" + st.showtimeId() + "/cancel", null, internal()).status()).isEqualTo(204);
        assertThat(OwnerSql.string("select sales_status from showtime_state where showtime_id = ?", st.showtimeId())).isEqualTo("CANCELLED");
    }

    @Test
    void tenantUpsertUpdatesStatus() {
        var t = tenant();
        http.put("/internal/tenants/" + t.id(), Map.of("id", t.id(), "slug", t.slug(), "name", "X", "status", "LOCKED", "holdMinutes", 12,
                "maxSeatsPerHold", 6, "merchantCode", t.merchantCode(), "merchantSecret", t.merchantSecret()), internal());
        assertThat(OwnerSql.string("select status from tenant_ref where id = ?", t.id())).isEqualTo("LOCKED");
        assertThat(OwnerSql.count("select hold_minutes from tenant_ref where id = ?", t.id())).isEqualTo(12L);
    }

    @Test
    void tenantSyncWithoutOnlineSalesDefaultsEnabled() {
        var t = tenant();
        var r = http.put("/internal/tenants/" + t.id(), Map.of("id", t.id(), "slug", t.slug(), "name", "X", "status", "ACTIVE",
                "holdMinutes", 10, "maxSeatsPerHold", 8, "merchantCode", t.merchantCode(), "merchantSecret", t.merchantSecret()), internal());
        assertThat(r.status()).isEqualTo(204);
        var st = openShowtime(t, 5);
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
    }

    @Test
    void snapshotEndpointReturnsSeatsWithoutTenantHeader() {
        var t = tenant();
        var st = openShowtime(t, 4);
        var r = http.get("/internal/showtimes/" + st.showtimeId() + "/snapshot", internal());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("seats").size()).isEqualTo(4);
        assertThat(r.body().path("rows").asInt()).isEqualTo(1);
    }

    @Test
    void snapshotEndpointRequiresInternalToken() {
        var t = tenant();
        var st = openShowtime(t, 4);
        assertThat(http.get("/internal/showtimes/" + st.showtimeId() + "/snapshot", Map.of()).status()).isEqualTo(401);
        assertThat(http.get("/internal/showtimes/" + UUID.randomUUID() + "/snapshot", internal()).status()).isEqualTo(404);
    }

    @Test
    void encodedInternalPathRejectedWithoutToken() throws Exception {
        var res = java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://localhost:" + port + "/%69nternal/stats/tickets?from=2020-01-01T00:00:00Z")).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isIn(401, 403);
    }

    @Test
    void internalWithoutTokenIs401() {
        assertThat(http.put("/internal/tenants/" + UUID.randomUUID(), Map.of(), Map.of()).status()).isEqualTo(401);
    }
}
