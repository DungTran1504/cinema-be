package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.core.support.RecordingBookingSync;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestJwt;
import com.cinema.testsupport.TestResponse;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class MovieApiTest extends CoreTestBase {

    TenantFixture tenant;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
    }

    @Test
    void createAndListByStatus() {
        createMovie(tenant.ownerToken(), "Hành Tinh Cuối Cùng", 128);
        http.post("/api/v1/core/admin/movies", Map.of("title", "Cuộc Đua Cuối Năm", "durationMinutes", 115, "ageRating", "T16",
                "status", "COMING_SOON"), TestHttp.bearer(tenant.ownerToken()));
        var now = http.get("/api/v1/core/admin/movies?status=NOW_SHOWING", TestHttp.bearer(tenant.ownerToken()));
        assertThat(now.body().size()).isEqualTo(1);
        assertThat(now.body().get(0).path("title").asString()).isEqualTo("Hành Tinh Cuối Cùng");
    }

    @Test
    void invalidAgeRatingRejected() {
        var r = http.post("/api/v1/core/admin/movies", Map.of("title", "X", "durationMinutes", 90, "ageRating", "R"),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void updateMovie() {
        var id = createMovie(tenant.ownerToken(), "Phim A", 90);
        var r = http.put("/api/v1/core/admin/movies/" + id, Map.of("title", "Phim A (bản mới)", "durationMinutes", 95, "ageRating", "P",
                "status", "STOPPED"), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("status")).isEqualTo("STOPPED");
    }

    private TestResponse saveMovie(UUID id, String title, Integer version) {
        Map<String, Object> body = new HashMap<>(Map.of("title", title, "durationMinutes", 95, "ageRating", "T16", "status", "NOW_SHOWING"));
        if (version != null) {
            body.put("version", version);
        }
        return http.put("/api/v1/core/admin/movies/" + id, body, TestHttp.bearer(tenant.ownerToken()));
    }

    @Test
    void staleMovieVersionIsRejected() {
        UUID id = createMovie(tenant.ownerToken(), "Phim A", 90);
        var read = http.get("/api/v1/core/admin/movies", TestHttp.bearer(tenant.ownerToken()));
        assertThat(read.body().get(0).path("version").asInt(-1)).isZero();

        var first = saveMovie(id, "Phim A của người một", 0);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.body().path("version").asInt(-1)).isEqualTo(1);

        var second = saveMovie(id, "Phim A của người hai", 0);
        assertThat(second.status()).isEqualTo(409);
        assertThat(second.code()).isEqualTo("MOVIE_CHANGED");
        assertThat(second.text("message")).isEqualTo("Phim này vừa được người khác sửa");
        var after = http.get("/api/v1/core/admin/movies", TestHttp.bearer(tenant.ownerToken()));
        assertThat(after.body().get(0)).isEqualTo(first.body());
    }

    @Test
    void concurrentMovieSavesWithSameVersionOnlyOneWins() throws Exception {
        UUID id = createMovie(tenant.ownerToken(), "Phim A", 90);
        var results = race("select 1 from core.movie where id = ? for update", id, () -> saveMovie(id, "Của người một", 0),
                () -> saveMovie(id, "Của người hai", 0));
        assertThat(results).extracting(TestResponse::status).containsExactlyInAnyOrder(200, 409);
        var winner = results.stream().filter(r -> r.status() == 200).findFirst().orElseThrow();
        var after = http.get("/api/v1/core/admin/movies", TestHttp.bearer(tenant.ownerToken()));
        assertThat(after.body().get(0)).isEqualTo(winner.body());
    }

    @Test
    void movieUpdateWithoutVersionStillWorks() {
        UUID id = createMovie(tenant.ownerToken(), "Phim A", 90);
        assertThat(saveMovie(id, "Phim B", null).status()).isEqualTo(200);
        var r = saveMovie(id, "Phim C", null);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("title")).isEqualTo("Phim C");
        assertThat(r.body().path("version").asInt(-1)).isEqualTo(2);
    }

    private TestResponse saveAs(String token, UUID id, String title, String status, Integer version) {
        Map<String, Object> body = new HashMap<>(Map.of("title", title, "durationMinutes", 90, "ageRating", "T13"));
        if (status != null) {
            body.put("status", status);
        }
        if (version != null) {
            body.put("version", version);
        }
        return http.put("/api/v1/core/admin/movies/" + id, body, TestHttp.bearer(token));
    }

    private String manager() {
        return jwt(tenant, "CINEMA_MANAGER");
    }

    private JsonNode onlyMovie() {
        return http.get("/api/v1/core/admin/movies", TestHttp.bearer(tenant.ownerToken())).body().get(0);
    }

    /** Phim có một suất đang bán, để lần đổi trạng thái nào lọt cũng gọi sang booking. */
    private UUID movieOnSale() {
        UUID room = createRoom(tenant.ownerToken(), pricedCinema("Cụm 1"), Layouts.twoBySix());
        UUID movie = createMovie(tenant.ownerToken(), "Phim A", 90);
        openAll(createShowtime(tenant.ownerToken(), room, movie, "2030-12-12T19:30:00+07:00"));
        return movie;
    }

    private void assertOwnerOnly(UUID movie, String status) {
        var before = onlyMovie();
        bookingSync.onlineSales().clear();
        var r = saveAs(manager(), movie, "Tên mới", status, before.path("version").asInt());
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.code()).isEqualTo("OWNER_ONLY");
        assertThat(r.text("message")).isEqualTo("Chỉ chủ rạp được cho phim ngừng chiếu hoặc chiếu lại");
        assertThat(onlyMovie()).isEqualTo(before);
        assertThat(bookingSync.onlineSales()).isEmpty();
    }

    @Test
    void managerCannotStopOrResumeMovie() {
        UUID movie = movieOnSale();
        assertOwnerOnly(movie, "STOPPED");
        assertThat(saveAs(tenant.ownerToken(), movie, "Phim A", "STOPPED", null).status()).isEqualTo(200);
        assertOwnerOnly(movie, "NOW_SHOWING");
        assertOwnerOnly(movie, "COMING_SOON");
    }

    /** Thiếu trạng thái là COMING_SOON, tức là chiếu lại. */
    @Test
    void managerSavingWithoutStatusCannotResumeMovie() {
        UUID movie = movieOnSale();
        assertThat(saveAs(tenant.ownerToken(), movie, "Phim A", "STOPPED", null).status()).isEqualTo(200);
        assertOwnerOnly(movie, null);
    }

    @Test
    void managerCanEditStoppedMovieTitle() {
        UUID movie = movieOnSale();
        saveAs(tenant.ownerToken(), movie, "Phim A", "STOPPED", null);
        bookingSync.onlineSales().clear();
        var r = saveAs(manager(), movie, "Phim A (bản mới)", "STOPPED", 1);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("title")).isEqualTo("Phim A (bản mới)");
        assertThat(r.text("status")).isEqualTo("STOPPED");
        assertThat(bookingSync.onlineSales()).extracting(RecordingBookingSync.OnlineSales::enabled).containsExactly(false);
    }

    @Test
    void managerCanMoveMovieBetweenComingAndShowing() {
        UUID movie = movieOnSale();
        assertThat(saveAs(manager(), movie, "Phim A", "COMING_SOON", null).status()).isEqualTo(200);
        assertThat(saveAs(manager(), movie, "Phim A", "NOW_SHOWING", null).text("status")).isEqualTo("NOW_SHOWING");
    }

    @Test
    void ownerWhoIsAlsoManagerCanStopMovie() {
        UUID movie = movieOnSale();
        String both = TestJwt.issue(UUID.randomUUID(), tenant.id(), List.of("CINEMA_MANAGER", "TENANT_OWNER"), List.of());
        assertThat(saveAs(both, movie, "Phim A", "STOPPED", null).status()).isEqualTo(200);
    }

    /** Bản đang sửa đã cũ thì báo người khác vừa sửa, để tải lại rồi mới biết phim đã ngừng chiếu. */
    @Test
    void managerWithStaleVersionGetsMovieChanged() {
        UUID movie = movieOnSale();
        assertThat(saveAs(tenant.ownerToken(), movie, "Phim A", "STOPPED", 0).status()).isEqualTo(200);
        var r = saveAs(manager(), movie, "Tên mới", "NOW_SHOWING", 0);
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("MOVIE_CHANGED");
    }

    private UUID pricedCinema(String name) {
        UUID id = createCinema(tenant.ownerToken(), name);
        http.put("/api/v1/core/admin/cinemas/" + id + "/prices", Map.of("NORMAL", 75000, "VIP", 95000, "COUPLE", 180000),
                TestHttp.bearer(tenant.ownerToken()));
        return id;
    }

    private void openAll(UUID... ids) {
        assertThat(open(tenant.ownerToken(), ids).body()).hasSize(ids.length).allMatch(n -> n.path("ok").asBoolean());
    }

    private void cancel(UUID id) {
        assertThat(http.post("/api/v1/core/admin/showtimes/" + id + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken())).status())
                .isEqualTo(200);
    }

    /** Dòng đếm của phim, theo thứ tự tuần này, sắp chiếu, đang bán. */
    private long[] stats(String token, UUID movie) {
        var r = http.get("/api/v1/core/admin/movies/stats", TestHttp.bearer(token));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).extracting(n -> n.path("movieId").asString()).containsExactly(movie.toString());
        var n = r.body().get(0);
        return new long[] {n.path("weekShows").asLong(-1), n.path("upcomingShows").asLong(-1), n.path("onSaleShows").asLong(-1)};
    }

    private void now(String at) {
        clock.setInstant(OffsetDateTime.parse(at).toInstant());
    }

    @Test
    void statsCountThisWeekOnly() {
        UUID cinema = createCinema(tenant.ownerToken(), "Cụm 1");
        UUID room1 = createRoom(tenant.ownerToken(), cinema, Layouts.twoBySix());
        UUID room2 = createRoom(tenant.ownerToken(), cinema, Layouts.twoBySix());
        UUID movie = createMovie(tenant.ownerToken(), "Phim A", 90);
        createShowtime(tenant.ownerToken(), room1, movie, "2030-12-08T23:30:00+07:00");
        createShowtime(tenant.ownerToken(), room2, movie, "2030-12-09T00:00:00+07:00");
        createShowtime(tenant.ownerToken(), room1, movie, "2030-12-15T23:30:00+07:00");
        createShowtime(tenant.ownerToken(), room2, movie, "2030-12-16T00:00:00+07:00");
        cancel(createShowtime(tenant.ownerToken(), room1, movie, "2030-12-12T19:30:00+07:00"));

        now("2030-12-11T12:00:00+07:00");
        assertThat(stats(tenant.ownerToken(), movie)[0]).isEqualTo(2L);
        // Tuần đổi lúc 0 giờ thứ Hai giờ VN, khi UTC còn là Chủ Nhật.
        now("2030-12-15T23:59:59+07:00");
        assertThat(stats(tenant.ownerToken(), movie)[0]).isEqualTo(2L);
        now("2030-12-16T00:00:00+07:00");
        assertThat(stats(tenant.ownerToken(), movie)[0]).isEqualTo(1L);
    }

    @Test
    void statsSplitUpcomingAndOnSale() {
        UUID cinema1 = pricedCinema("Cụm 1");
        UUID cinema2 = pricedCinema("Cụm 2");
        UUID room1 = createRoom(tenant.ownerToken(), cinema1, Layouts.twoBySix());
        UUID room2 = createRoom(tenant.ownerToken(), cinema2, Layouts.twoBySix());
        UUID movie = createMovie(tenant.ownerToken(), "Phim A", 90);
        createMovie(tenant.ownerToken(), "Phim chưa xếp suất", 90);
        UUID closedNow = createShowtime(tenant.ownerToken(), room1, movie, "2030-12-11T11:45:00+07:00");
        UUID onSale = createShowtime(tenant.ownerToken(), room1, movie, "2030-12-11T14:00:00+07:00");
        createShowtime(tenant.ownerToken(), room1, movie, "2030-12-11T16:00:00+07:00");
        UUID cancelled = createShowtime(tenant.ownerToken(), room1, movie, "2030-12-11T18:00:00+07:00");
        UUID startsNow = createShowtime(tenant.ownerToken(), room2, movie, "2030-12-11T12:00:00+07:00");
        createShowtime(tenant.ownerToken(), room2, movie, "2030-12-11T14:00:00+07:00");
        openAll(closedNow, onSale, cancelled, startsNow);
        cancel(cancelled);

        now("2030-12-11T12:00:00+07:00");
        assertThat(stats(tenant.ownerToken(), movie)).containsExactly(5L, 3L, 2L);
        // Phim dùng chung cả rạp nên quản lý một cụm vẫn thấy số của mọi cụm.
        assertThat(stats(jwt(tenant, "CINEMA_MANAGER", cinema2), movie)).containsExactly(5L, 3L, 2L);
    }

    @Test
    void statsKeepSundayNightShowOnSaleAfterMidnight() {
        UUID room = createRoom(tenant.ownerToken(), pricedCinema("Cụm 1"), Layouts.twoBySix());
        UUID movie = createMovie(tenant.ownerToken(), "Phim A", 90);
        openAll(createShowtime(tenant.ownerToken(), room, movie, "2030-12-15T23:55:00+07:00"));
        now("2030-12-16T00:05:00+07:00");
        assertThat(stats(tenant.ownerToken(), movie)).containsExactly(0L, 0L, 1L);
    }

    @Test
    void cashierCannotReadStats() {
        var r = http.get("/api/v1/core/admin/movies/stats", TestHttp.bearer(jwt(tenant, "CASHIER")));
        assertThat(r.status()).isEqualTo(403);
    }
}
