package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.testsupport.TestHttp;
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
}
