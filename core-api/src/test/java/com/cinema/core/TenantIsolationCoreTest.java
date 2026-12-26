package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenantIsolationCoreTest extends CoreTestBase {

    @Test
    void ownerOfTenantBCannotSeeTenantACinema() {
        var a = newTenant();
        var b = newTenant();
        UUID cinemaOfA = createCinema(a.ownerToken(), "Cụm A");
        UUID roomOfA = createRoom(a.ownerToken(), cinemaOfA, Layouts.twoBySix());
        assertThat(http.get("/api/v1/core/admin/rooms/" + roomOfA, TestHttp.bearer(b.ownerToken())).status()).isEqualTo(404);
        assertThat(http.get("/api/v1/core/admin/cinemas", TestHttp.bearer(b.ownerToken())).body().size()).isZero();
    }

    @Test
    void movieStatsCountOwnTenantOnly() {
        var a = newTenant();
        var b = newTenant();
        UUID movieOfA = movieWithShows(a, "2030-12-12T19:30:00+07:00", "2030-12-13T19:30:00+07:00");
        UUID movieOfB = movieWithShows(b, "2030-12-12T19:30:00+07:00");
        assertThat(upcomingByMovie(a)).isEqualTo(Map.of(movieOfA.toString(), 2L));
        assertThat(upcomingByMovie(b)).isEqualTo(Map.of(movieOfB.toString(), 1L));
    }

    private UUID movieWithShows(TenantFixture t, String... startsAt) {
        UUID room = createRoom(t.ownerToken(), createCinema(t.ownerToken(), "Cụm 1"), Layouts.twoBySix());
        UUID movie = createMovie(t.ownerToken(), "Phim chung tên", 90);
        for (String at : startsAt) {
            createShowtime(t.ownerToken(), room, movie, at);
        }
        return movie;
    }

    private Map<String, Long> upcomingByMovie(TenantFixture t) {
        Map<String, Long> shows = new HashMap<>();
        http.get("/api/v1/core/admin/movies/stats", TestHttp.bearer(t.ownerToken())).body()
                .forEach(n -> shows.put(n.path("movieId").asString(), n.path("upcomingShows").asLong(-1)));
        return shows;
    }

    @Test
    void priceBoardOfOtherTenantIs404() {
        var a = newTenant();
        var b = newTenant();
        UUID cinemaOfA = createCinema(a.ownerToken(), "Cụm A");
        assertThat(priceBoard(a, cinemaOfA).status()).isEqualTo(200);
        assertThat(priceBoard(b, cinemaOfA).status()).isEqualTo(404);
    }

    /** user_account không có RLS nên câu đọc tên phải tự lọc theo rạp. */
    @Test
    void priceBoardDoesNotNameUserOfOtherTenant() {
        var a = newTenant();
        var b = newTenant();
        UUID cinemaOfA = createCinema(a.ownerToken(), "Cụm A");
        http.put("/api/v1/core/admin/cinemas/" + cinemaOfA + "/prices", Map.of("VIP", 95000), TestHttp.bearer(a.ownerToken()));
        assertThat(priceBoard(a, cinemaOfA).text("updatedBy")).isEqualTo("Chủ rạp");
        OwnerSql.update("update core.price set updated_by = (select id from core.user_account where email = ?) where cinema_id = ?",
                b.ownerEmail(), cinemaOfA);
        assertThat(priceBoard(a, cinemaOfA).body().path("updatedBy").isNull()).isTrue();
    }

    private TestResponse priceBoard(TenantFixture t, UUID cinema) {
        return http.get("/api/v1/core/admin/cinemas/" + cinema + "/price-board", TestHttp.bearer(t.ownerToken()));
    }

    @Test
    void platformListShowsCinemaCount() {
        var a = newTenant();
        createCinema(a.ownerToken(), "Cụm 1");
        createCinema(a.ownerToken(), "Cụm 2");
        var list = http.get("/api/v1/core/platform/tenants", TestHttp.bearer(platform));
        list.body().forEach(n -> {
            if (n.path("id").asString().equals(a.id().toString())) {
                assertThat(n.path("cinemaCount").asLong()).isEqualTo(2L);
            }
        });
    }
}
