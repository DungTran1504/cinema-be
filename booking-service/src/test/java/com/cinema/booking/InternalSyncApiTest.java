package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class InternalSyncApiTest extends BookingTestBase {

    @Test
    void inventoryPutIsIdempotent() {
        var t = tenant();
        var st = openShowtime(t, 20);
        var again = http.put("/internal/showtimes/" + st.showtimeId() + "/inventory", lastInventoryBody, internal());
        assertThat(again.status()).isEqualTo(204);
        assertThat(OwnerSql.count("select count(*) from seat_inventory where showtime_id = ?", st.showtimeId())).isEqualTo(20L);
    }

    /** Lần mở trước mất phản hồi, quản lý sửa giờ, phòng, giá rồi mở lại. */
    @Test
    void reopenWithEditedShowtimeReplacesSnapshot() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 4);
        assertThat(snapshot(st).path("seats").size()).isEqualTo(4);
        String newStart = Instant.parse(String.valueOf(lastInventoryBody.get("startsAt"))).plusSeconds(1800).toString();
        UUID seat = UUID.randomUUID();
        var edited = edited(Map.of("startsAt", newStart, "roomName", "Phòng 9", "seats", List.of(
                Map.of("seatId", seat, "label", "A1", "type", "VIP", "price", 99_000, "blocked", false, "row", 0, "col", 0, "span", 1))));

        assertThat(putInventory(st, edited).status()).isEqualTo(204);

        assertThat(OwnerSql.count("select count(*) from seat_inventory where showtime_id = ?", st.showtimeId())).isEqualTo(1L);
        assertThat(OwnerSql.count("select price from seat_inventory where showtime_id = ? and seat_id = ?", st.showtimeId(), seat)).isEqualTo(99_000L);
        // Sơ đồ đã nằm trong cache phải bị bỏ (publisher chạy sau commit, trên luồng riêng).
        for (int i = 0; i < 100 && snapshot(st).path("seats").size() != 1; i++) {
            Thread.sleep(20);
        }
        var now = snapshot(st);
        assertThat(now.path("seats").size()).isEqualTo(1);
        assertThat(Instant.parse(now.path("startsAt").asString())).isEqualTo(Instant.parse(newStart));
        assertThat(OwnerSql.string("select room_name from showtime_state where showtime_id = ?", st.showtimeId())).isEqualTo("Phòng 9");
    }

    @Test
    void reopenAfterCancelPutsShowtimeBackOnSale() {
        var t = tenant();
        var st = openShowtime(t, 4);
        http.post("/internal/showtimes/" + st.showtimeId() + "/cancel", null, internal());
        assertThat(putInventory(st, lastInventoryBody).status()).isEqualTo(204);
        assertThat(OwnerSql.string("select sales_status from showtime_state where showtime_id = ?", st.showtimeId())).isEqualTo("ON_SALE");
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
    }

    @Test
    void reopenEditedShowtimeWithTakenSeatIs409ButSameBodyIsAccepted() {
        var t = tenant();
        var st = openShowtime(t, 4);
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
        long version = version(st);

        assertThat(putInventory(st, lastInventoryBody).status()).isEqualTo(204);

        var r = putInventory(st, edited(Map.of("roomName", "Phòng 9")));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("HAS_TICKETS");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
        assertThat(version(st)).isEqualTo(version);
    }

    private Map<String, Object> edited(Map<String, Object> changes) {
        var body = new HashMap<>(lastInventoryBody);
        body.putAll(changes);
        return body;
    }

    private TestResponse putInventory(Opened st, Map<String, Object> body) {
        return http.put("/internal/showtimes/" + st.showtimeId() + "/inventory", body, internal());
    }

    private JsonNode snapshot(Opened st) {
        return http.get("/internal/showtimes/" + st.showtimeId() + "/snapshot", internal()).body();
    }

    private static long version(Opened st) {
        return OwnerSql.count("select version from showtime_state where showtime_id = ?", st.showtimeId());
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
                java.net.URI.create("http://localhost:" + port + "/%69nternal/stats/platform?from=2020-01-01T00:00:00Z")).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isIn(401, 403);
    }

    @Test
    void internalWithoutTokenIs401() {
        assertThat(http.put("/internal/tenants/" + UUID.randomUUID(), Map.of(), Map.of()).status()).isEqualTo(401);
    }
}
