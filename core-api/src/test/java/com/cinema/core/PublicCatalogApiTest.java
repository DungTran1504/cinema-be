package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.testsupport.TestResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PublicCatalogApiTest extends CoreTestBase {

    TenantFixture tenant;
    UUID cinema;
    UUID room1;
    UUID room2;
    UUID movie;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        cinema = createCinema(tenant.ownerToken(), "Cụm 1");
        room1 = createRoom(tenant.ownerToken(), cinema, Layouts.twoBySix());
        room2 = createRoom(tenant.ownerToken(), cinema, Layouts.twoBySix());
        http.put("/api/v1/core/admin/cinemas/" + cinema + "/prices", Map.of("NORMAL", 75000, "VIP", 95000, "COUPLE", 180000),
                com.cinema.testsupport.TestHttp.bearer(tenant.ownerToken()));
        movie = createMovie(tenant.ownerToken(), "Mùa Hè Ở Phố Cũ", 105);
    }

    private TestResponse pub(String path) {
        return http.get("/api/v1/core/public" + path, Map.of("X-Tenant", tenant.slug()));
    }

    private List<String> startsAt(String date) {
        List<String> r = new ArrayList<>();
        pub("/showtimes?cinemaId=" + cinema + "&date=" + date).body().forEach(n -> r.add(n.path("startsAt").asString()));
        return r;
    }

    @Test
    void showtimesNearMidnightBelongToVietnamDate() {
        UUID a = createShowtime(tenant.ownerToken(), room1, movie, "2030-12-12T23:30:00+07:00");
        UUID b = createShowtime(tenant.ownerToken(), room2, movie, "2030-12-13T00:15:00+07:00");
        open(tenant.ownerToken(), a, b);
        assertThat(startsAt("2030-12-12")).containsExactly("2030-12-12T16:30:00Z");
        assertThat(startsAt("2030-12-13")).containsExactly("2030-12-12T17:15:00Z");
    }

    @Test
    void draftShowtimeHiddenFromPublic() {
        UUID draft = createShowtime(tenant.ownerToken(), room1, movie, "2030-12-12T19:30:00+07:00");
        assertThat(startsAt("2030-12-12")).isEmpty();
        assertThat(pub("/showtimes/" + draft).status()).isEqualTo(404);
    }

    @Test
    void showtimeDetailHasNamesAndPrices() {
        UUID id = createShowtime(tenant.ownerToken(), room1, movie, "2030-12-12T19:30:00+07:00");
        open(tenant.ownerToken(), id);
        var r = pub("/showtimes/" + id);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("movie").path("title").asString()).isEqualTo("Mùa Hè Ở Phố Cũ");
        assertThat(r.text("cinemaName")).isEqualTo("Cụm 1");
        assertThat(r.text("roomName")).isEqualTo("Phòng 1");
    }

    @Test
    void tenantInfoAndCinemasAndMovies() {
        open(tenant.ownerToken(), createShowtime(tenant.ownerToken(), room1, movie, "2030-12-12T19:30:00+07:00"));
        assertThat(pub("/tenant").text("slug")).isEqualTo(tenant.slug());
        assertThat(pub("/cinemas").body().size()).isEqualTo(1);
        assertThat(pub("/movies?status=NOW_SHOWING").body().size()).isEqualTo(1);
        assertThat(pub("/movies/" + movie).text("title")).isEqualTo("Mùa Hè Ở Phố Cũ");
    }

    private List<String> publicCinemas() {
        List<String> r = new ArrayList<>();
        pub("/cinemas").body().forEach(n -> r.add(n.path("name").asString()));
        return r;
    }

    @Test
    void cinemaIsPublicOnceItHasAnOpenedShowtime() {
        var owner = com.cinema.testsupport.TestHttp.bearer(tenant.ownerToken());
        createCinema(tenant.ownerToken(), "Cụm sắp khai trương");
        assertThat(publicCinemas()).isEmpty();
        UUID show = createShowtime(tenant.ownerToken(), room1, movie, "2030-12-12T10:00:00+07:00");
        assertThat(publicCinemas()).isEmpty();
        open(tenant.ownerToken(), show);
        assertThat(publicCinemas()).containsExactly("Cụm 1");
        http.post("/api/v1/core/admin/showtimes/" + show + "/cancel", Map.of(), owner);
        assertThat(publicCinemas()).isEmpty();

        // Suất đã qua giờ vẫn tính: cụm không biến mất khi chưa mở lịch tuần sau.
        open(tenant.ownerToken(), createShowtime(tenant.ownerToken(), room1, movie, "2030-12-12T19:30:00+07:00"));
        clock.setInstant(java.time.Instant.parse("2030-12-20T00:00:00Z"));
        assertThat(publicCinemas()).containsExactly("Cụm 1");
        assertThat(http.get("/api/v1/core/admin/cinemas", owner).body()).extracting(n -> n.path("name").asString())
                .containsExactly("Cụm 1", "Cụm sắp khai trương");
    }

    @Test
    void unknownSlugIs404() {
        assertThat(http.get("/api/v1/core/public/cinemas", Map.of("X-Tenant", "khong-co")).status()).isEqualTo(404);
    }

    @Test
    void lockedTenantPublicIs403() {
        http.patch("/api/v1/core/platform/tenants/" + tenant.id(), Map.of("status", "LOCKED"), com.cinema.testsupport.TestHttp.bearer(platform));
        // resolver cache 30 giây: rạp mới tạo chưa từng được tra cứu nên đọc trạng thái mới
        assertThat(pub("/cinemas").code()).isEqualTo("TENANT_LOCKED");
    }

    @Test
    void tenantInfoHasOnlineSalesEnabled() {
        assertThat(pub("/tenant").body().path("onlineSalesEnabled").asBoolean()).isTrue();
    }

    @Test
    void tenantInfoHasMaxSeatsPerHold() {
        assertThat(pub("/tenant").body().path("maxSeatsPerHold").asInt()).isEqualTo(8);
        http.put("/api/v1/core/admin/settings", Map.of("holdMinutes", 10, "maxSeatsPerHold", 6),
                com.cinema.testsupport.TestHttp.bearer(tenant.ownerToken()));
        assertThat(pub("/tenant").body().path("maxSeatsPerHold").asInt()).isEqualTo(6);
    }
}
