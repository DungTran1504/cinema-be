package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CinemaRoomApiTest extends CoreTestBase {

    TenantFixture tenant;
    UUID cinemaId;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        cinemaId = createCinema(tenant.ownerToken(), "Mây Xanh Quận 1");
    }

    @Test
    void createRoomReturnsSeatCounts() {
        var r = http.post("/api/v1/core/admin/cinemas/" + cinemaId + "/rooms",
                Map.of("name", "Phòng 1", "layout", Layouts.twoBySix()), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().path("seatCounts").path("NORMAL").asLong()).isEqualTo(6L);
        assertThat(r.body().path("seatCounts").path("COUPLE").asLong()).isEqualTo(3L);
        assertThat(r.body().path("layout").path("seats").size()).isEqualTo(9);
    }

    @Test
    void invalidLayoutIs400() {
        UUID roomId = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        var bad = Layouts.layout(2, 6, List.of("A", "B"), List.of(Layouts.seat(0, 0, 1, "COUPLE", "A1")));
        var r = http.put("/api/v1/core/admin/rooms/" + roomId, Map.of("name", "Phòng 1", "layout", bad), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("LAYOUT_INVALID");
        assertThat(r.body().path("details").path("errors").size()).isPositive();
    }

    @Test
    void putRoomReplacesSeats() {
        UUID roomId = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        var r = http.put("/api/v1/core/admin/rooms/" + roomId, Map.of("name", "Phòng 3", "layout", Layouts.sampleRoom3()),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("name")).isEqualTo("Phòng 3");
        assertThat(r.body().path("seatCounts").path("COUPLE").asLong()).isEqualTo(8L);
    }

    @Test
    void managerOfOtherCinemaForbidden() {
        UUID roomId = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        UUID otherCinema = createCinema(tenant.ownerToken(), "Mây Xanh Thủ Đức");
        var r = http.get("/api/v1/core/admin/rooms/" + roomId, TestHttp.bearer(jwt(tenant, "CINEMA_MANAGER", otherCinema)));
        assertThat(r.status()).isEqualTo(403);
    }

    @Test
    void managerSeesOnlyOwnCinemas() {
        UUID other = createCinema(tenant.ownerToken(), "Mây Xanh Thủ Đức");
        var r = http.get("/api/v1/core/admin/cinemas", TestHttp.bearer(jwt(tenant, "CINEMA_MANAGER", other)));
        assertThat(r.body().size()).isEqualTo(1);
        assertThat(r.body().get(0).path("id").asString()).isEqualTo(other.toString());
    }

    @Test
    void cashierCannotCreateCinema() {
        var r = http.post("/api/v1/core/admin/cinemas", Map.of("name", "X"), TestHttp.bearer(jwt(tenant, "CASHIER")));
        assertThat(r.status()).isEqualTo(403);
    }

    @Test
    void pricesRoundTrip() {
        var put = http.put("/api/v1/core/admin/cinemas/" + cinemaId + "/prices",
                Map.of("NORMAL", 75000, "VIP", 95000, "COUPLE", 180000), TestHttp.bearer(tenant.ownerToken()));
        assertThat(put.status()).isEqualTo(200);
        var get = http.get("/api/v1/core/admin/cinemas/" + cinemaId + "/prices", TestHttp.bearer(tenant.ownerToken()));
        assertThat(get.body().path("VIP").asLong()).isEqualTo(95000L);
    }

    private TestResponse saveRoom(UUID roomId, Object layout, Integer version) {
        Map<String, Object> body = new HashMap<>(Map.of("name", "Phòng 1", "layout", layout));
        if (version != null) {
            body.put("version", version);
        }
        return http.put("/api/v1/core/admin/rooms/" + roomId, body, TestHttp.bearer(tenant.ownerToken()));
    }

    @Test
    void staleRoomVersionIsRejected() {
        UUID roomId = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        var read = http.get("/api/v1/core/admin/rooms/" + roomId, TestHttp.bearer(tenant.ownerToken()));
        assertThat(read.body().path("version").asInt(-1)).isZero();

        var first = saveRoom(roomId, Layouts.sampleRoom3(), 0);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.body().path("version").asInt()).isEqualTo(1);

        var second = saveRoom(roomId, Layouts.withBroken(Layouts.twoBySix(), "A6"), 0);
        assertThat(second.status()).isEqualTo(409);
        assertThat(second.code()).isEqualTo("ROOM_CHANGED");
        assertThat(second.text("message")).isEqualTo("Phòng này vừa được người khác sửa");
        var after = http.get("/api/v1/core/admin/rooms/" + roomId, TestHttp.bearer(tenant.ownerToken()));
        assertThat(after.body()).isEqualTo(first.body());
    }

    @Test
    void concurrentRoomSavesWithSameVersionOnlyOneWins() throws Exception {
        UUID roomId = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        var results = race("select 1 from core.room where id = ? for update", roomId,
                () -> saveRoom(roomId, Layouts.sampleRoom3(), 0), () -> saveRoom(roomId, Layouts.withBroken(Layouts.twoBySix(), "A6"), 0));
        assertThat(results).extracting(TestResponse::status).containsExactlyInAnyOrder(200, 409);
        var winner = results.stream().filter(r -> r.status() == 200).findFirst().orElseThrow();
        var after = http.get("/api/v1/core/admin/rooms/" + roomId, TestHttp.bearer(tenant.ownerToken()));
        assertThat(after.body()).isEqualTo(winner.body());
    }

    @Test
    void roomUpdateWithoutVersionStillWorks() {
        UUID roomId = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        assertThat(saveRoom(roomId, Layouts.sampleRoom3(), null).status()).isEqualTo(200);
        var r = saveRoom(roomId, Layouts.twoBySix(), null);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("version").asInt()).isEqualTo(2);
        assertThat(r.body().path("layout").path("seats").size()).isEqualTo(9);
    }

    @Test
    void roomsReportOnSaleShows() {
        UUID busy = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        UUID idle = createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        http.put("/api/v1/core/admin/cinemas/" + cinemaId + "/prices", Map.of("NORMAL", 75000, "VIP", 95000, "COUPLE", 180000),
                TestHttp.bearer(tenant.ownerToken()));
        UUID movie = createMovie(tenant.ownerToken(), "Hành Tinh Cuối Cùng", 128);
        UUID onSale = createShowtime(tenant.ownerToken(), busy, movie, "2030-12-12T19:30:00+07:00");
        UUID cancelled = createShowtime(tenant.ownerToken(), busy, movie, "2030-12-13T19:30:00+07:00");
        UUID salesClosed = createShowtime(tenant.ownerToken(), busy, movie, "2020-12-12T19:30:00+07:00");
        createShowtime(tenant.ownerToken(), busy, movie, "2030-12-14T19:30:00+07:00");
        assertThat(open(tenant.ownerToken(), onSale, cancelled, salesClosed).body()).allMatch(n -> n.path("ok").asBoolean());
        assertThat(http.post("/api/v1/core/admin/showtimes/" + cancelled + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken()))
                .status()).isEqualTo(200);

        var rooms = http.get("/api/v1/core/admin/cinemas/" + cinemaId + "/rooms", TestHttp.bearer(tenant.ownerToken())).body();
        assertThat(rooms).extracting(n -> n.path("id").asString()).containsExactly(busy.toString(), idle.toString());
        assertThat(rooms).extracting(n -> n.path("onSaleShows").asLong(-1)).containsExactly(1L, 0L);
        var one = http.get("/api/v1/core/admin/rooms/" + busy, TestHttp.bearer(tenant.ownerToken()));
        assertThat(one.body().path("onSaleShows").asLong(-1)).isEqualTo(1L);
    }

    @Test
    void cinemasReportRoomCount() {
        createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        createRoom(tenant.ownerToken(), cinemaId, Layouts.twoBySix());
        var created = http.post("/api/v1/core/admin/cinemas", Map.of("name", "Mây Xanh Thủ Đức"), TestHttp.bearer(tenant.ownerToken()));
        assertThat(created.body().path("roomCount").asLong(-1)).isZero();

        var all = http.get("/api/v1/core/admin/cinemas", TestHttp.bearer(tenant.ownerToken())).body();
        assertThat(all).extracting(n -> n.path("id").asString()).containsExactly(cinemaId.toString(), created.text("id"));
        assertThat(all).extracting(n -> n.path("roomCount").asLong(-1)).containsExactly(2L, 0L);
        var own = http.get("/api/v1/core/admin/cinemas", TestHttp.bearer(jwt(tenant, "CINEMA_MANAGER", cinemaId))).body();
        assertThat(own).extracting(n -> n.path("roomCount").asLong(-1)).containsExactly(2L);
        var updated = http.put("/api/v1/core/admin/cinemas/" + cinemaId, Map.of("name", "Mây Xanh Quận 1", "openingHours", "8:00–24:00"),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(updated.body().path("roomCount").asLong(-1)).isEqualTo(2L);
        assertThat(updated.text("openingHours")).isEqualTo("8:00–24:00");
    }
}
