package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.core.support.RecordingBookingSync.OnlineSales;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Phim ngừng chiếu: suất đang mở ngừng bán online, quầy vẫn bán. */
class StoppedMovieSalesTest extends CoreTestBase {

    static final String DAY = "2030-12-11";

    TenantFixture tenant;
    UUID cinema;
    UUID room;
    UUID movie;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        cinema = createCinema(tenant.ownerToken(), "Cụm 1");
        room = createRoom(tenant.ownerToken(), cinema, Layouts.twoBySix());
        http.put("/api/v1/core/admin/cinemas/" + cinema + "/prices", Map.of("NORMAL", 75000, "VIP", 95000, "COUPLE", 180000),
                TestHttp.bearer(tenant.ownerToken()));
        movie = createMovie(tenant.ownerToken(), "Phim A", 90);
    }

    private TestResponse save(String status, Integer version) {
        Map<String, Object> body = new HashMap<>(Map.of("title", "Phim A", "durationMinutes", 90, "ageRating", "T13", "status", status));
        if (version != null) {
            body.put("version", version);
        }
        return http.put("/api/v1/core/admin/movies/" + movie, body, TestHttp.bearer(tenant.ownerToken()));
    }

    private void saved(String status) {
        var r = save(status, null);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("status")).isEqualTo(status);
    }

    private static void assertSyncFailed(TestResponse r) {
        assertThat(r.status()).isEqualTo(502);
        assertThat(r.code()).isEqualTo("SYNC_FAILED");
    }

    private JsonNode storedMovie() {
        return http.get("/api/v1/core/admin/movies", TestHttp.bearer(tenant.ownerToken())).body().get(0);
    }

    private UUID draft(String time) {
        return createShowtime(tenant.ownerToken(), room, movie, DAY + "T" + time + ":00+07:00");
    }

    private UUID opened(String time) {
        UUID id = draft(time);
        openOk(id);
        return id;
    }

    private void openOk(UUID id) {
        assertThat(open(tenant.ownerToken(), id).body().get(0).path("ok").asBoolean()).isTrue();
    }

    private OnlineSales call(boolean enabled, UUID... showtimes) {
        return new OnlineSales(tenant.id(), List.of(showtimes).stream().sorted((a, b) -> a.toString().compareTo(b.toString())).toList(), enabled);
    }

    private String publicStatus(UUID showtime) {
        return http.get("/api/v1/core/public/showtimes/" + showtime, Map.of("X-Tenant", tenant.slug())).text("status");
    }

    private String adminStatus(UUID showtime) {
        var list = http.get("/api/v1/core/admin/showtimes?cinemaId=" + cinema + "&date=" + DAY, TestHttp.bearer(tenant.ownerToken()));
        for (var n : list.body()) {
            if (n.path("id").asString().equals(showtime.toString())) {
                return n.path("status").asString();
            }
        }
        return null;
    }

    @Test
    void stopTurnsOffOnlineSalesOfOpenShowtimesOnly() {
        opened("10:00");
        UUID justStarted = opened("11:46");
        UUID later = opened("14:00");
        draft("16:00");
        http.post("/api/v1/core/admin/showtimes/" + opened("18:00") + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken()));
        UUID otherMovie = createMovie(tenant.ownerToken(), "Phim B", 90);
        openOk(createShowtime(tenant.ownerToken(), room, otherMovie, DAY + "T20:00:00+07:00"));
        clock.setInstant(OffsetDateTime.parse(DAY + "T12:00:00+07:00").toInstant());

        saved("STOPPED");
        assertThat(bookingSync.onlineSales()).containsExactly(call(false, justStarted, later));
        // Lưu lại phim đang ngừng chiếu cũng gọi, để tự sửa được lệch.
        saved("STOPPED");
        saved("NOW_SHOWING");
        saved("COMING_SOON");
        assertThat(bookingSync.onlineSales()).extracting(OnlineSales::enabled).containsExactly(false, false, true, true);
        assertThat(bookingSync.onlineSales().getLast()).isEqualTo(call(true, justStarted, later));
    }

    @Test
    void movieWithoutOpenShowtimeDoesNotCallBooking() {
        draft("14:00");
        saved("STOPPED");
        assertThat(bookingSync.onlineSales()).isEmpty();
    }

    @Test
    void bookingFailureKeepsMovie() {
        UUID show = opened("14:00");
        var before = storedMovie();
        bookingSync.failNext();
        assertSyncFailed(save("STOPPED", 0));
        assertThat(storedMovie()).isEqualTo(before);
        assertThat(publicStatus(show)).isEqualTo("ON_SALE");
        assertThat(save("STOPPED", 0).status()).isEqualTo(200);
    }

    /** Booking có thể đã tắt rồi mới mất phản hồi: trả cờ cũ, kẻo phim đang chiếu mà khách không mua được. */
    @Test
    void lostReplyPutsOldFlagBack() {
        UUID show = opened("14:00");
        var before = storedMovie();
        bookingSync.loseOnlineSalesReplies(1);
        assertSyncFailed(save("STOPPED", null));
        assertThat(bookingSync.onlineSales()).containsExactly(call(false, show), call(true, show));
        assertThat(storedMovie()).isEqualTo(before);
    }

    @Test
    void lostReplyOfPuttingBackIsStillSyncFailed() {
        UUID show = opened("14:00");
        saved("STOPPED");
        bookingSync.onlineSales().clear();
        bookingSync.loseOnlineSalesReplies(2);
        assertSyncFailed(save("NOW_SHOWING", null));
        assertThat(bookingSync.onlineSales()).containsExactly(call(true, show), call(false, show));
        assertThat(storedMovie().path("status").asString()).isEqualTo("STOPPED");
    }

    /** Bản booking cũ chưa có endpoint trả 404: không để admin tưởng là không tìm thấy phim. */
    @Test
    void rejectionByBookingIsSyncFailedWithoutPuttingBack() {
        UUID show = opened("14:00");
        bookingSync.onlineSalesReturns("NOT_FOUND");
        assertSyncFailed(save("STOPPED", null));
        assertThat(bookingSync.onlineSales()).containsExactly(call(false, show));
        assertThat(storedMovie().path("status").asString()).isEqualTo("NOW_SHOWING");
    }

    /** Người khác vừa sửa phim: từ chối mà vẫn gọi booking thì phim đang chiếu lại không bán online được. */
    @Test
    void staleVersionDoesNotCallBooking() {
        opened("14:00");
        saved("NOW_SHOWING");
        bookingSync.onlineSales().clear();
        assertThat(save("STOPPED", 0).code()).isEqualTo("MOVIE_CHANGED");
        assertThat(bookingSync.onlineSales()).isEmpty();
    }

    /** Sửa tên, poster không được phụ thuộc booking còn sống hay không. */
    @Test
    void bookingFailureDoesNotBlockEditKeepingOnlineSales() {
        UUID show = opened("14:00");
        bookingSync.loseOnlineSalesReplies(1);
        assertThat(save("NOW_SHOWING", null).status()).isEqualTo(200);
        assertThat(save("COMING_SOON", null).status()).isEqualTo(200);
        assertThat(bookingSync.onlineSales()).containsExactly(call(true, show), call(true, show));
        bookingSync.onlineSalesReturns("NOT_FOUND");
        assertThat(save("NOW_SHOWING", null).status()).isEqualTo(200);
        assertThat(storedMovie().path("status").asString()).isEqualTo("NOW_SHOWING");
    }

    @Test
    void flagPutBackIsTheOneReadUnderLock() throws Exception {
        UUID show = opened("14:00");
        var pool = Executors.newSingleThreadExecutor();
        try (var other = ownerTx(); var ps = other.prepareStatement("update core.movie set status = 'STOPPED' where id = ?")) {
            ps.setObject(1, movie);
            assertThat(ps.executeUpdate()).isEqualTo(1);
            bookingSync.loseOnlineSalesReplies(1);
            var saving = pool.submit(() -> save("NOW_SHOWING", null));
            awaitLockWaiters(1);
            other.commit();
            assertSyncFailed(saving.get(10, TimeUnit.SECONDS));
            assertThat(bookingSync.onlineSales()).containsExactly(call(true, show), call(false, show));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void openingShowtimeOfStoppedMovieIsCounterOnly() {
        saved("STOPPED");
        UUID stopped = opened("10:00");
        assertThat(bookingSync.inventory(stopped).onlineSales()).isFalse();
        assertThat(adminStatus(stopped)).isEqualTo("ON_SALE");
        for (String status : List.of("NOW_SHOWING", "COMING_SOON")) {
            saved(status);
            UUID show = opened(status.equals("NOW_SHOWING") ? "14:00" : "18:00");
            assertThat(bookingSync.inventory(show).onlineSales()).as(status).isTrue();
        }
    }

    @Test
    void openWaitsForMovieBeingStopped() throws Exception {
        UUID show = draft("14:00");
        var pool = Executors.newSingleThreadExecutor();
        try (var editor = ownerTx(); var ps = editor.prepareStatement("update core.movie set status = 'STOPPED' where id = ?")) {
            ps.setObject(1, movie);
            assertThat(ps.executeUpdate()).isEqualTo(1);
            var opening = pool.submit(() -> open(tenant.ownerToken(), show));
            awaitLockWaiters(1);
            editor.commit();
            assertThat(opening.get(10, TimeUnit.SECONDS).body().get(0).path("ok").asBoolean()).isTrue();
            assertThat(bookingSync.inventory(show).onlineSales()).isFalse();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void stopWaitsForShowtimeBeingOpened() throws Exception {
        UUID show = draft("14:00");
        var pool = Executors.newSingleThreadExecutor();
        try {
            var stopped = new CompletableFuture<TestResponse>();
            bookingSync.beforeOpen(() -> {
                stopped.completeAsync(() -> save("STOPPED", null), pool);
                awaitLockWaiters(1);
            });
            openOk(show);
            assertThat(bookingSync.inventory(show).onlineSales()).isTrue();
            assertThat(stopped.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
            assertThat(bookingSync.onlineSales()).containsExactly(call(false, show));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void publicShowtimeOfStoppedMovieIsClosed() {
        UUID show = opened("14:00");
        assertThat(publicStatus(show)).isEqualTo("ON_SALE");
        saved("STOPPED");
        assertThat(publicStatus(show)).isEqualTo("CLOSED");
        // Quầy và lịch chiếu vẫn thấy suất đang bán.
        assertThat(adminStatus(show)).isEqualTo("ON_SALE");
        saved("NOW_SHOWING");
        assertThat(publicStatus(show)).isEqualTo("ON_SALE");
    }

    @Test
    void publicListHidesShowtimesOfStoppedMovie() {
        UUID other = createMovie(tenant.ownerToken(), "Phim B", 90);
        UUID stopped = opened("14:00");
        UUID showing = createShowtime(tenant.ownerToken(), room, other, DAY + "T18:00:00+07:00");
        openOk(showing);
        assertThat(publicList()).containsExactly(stopped.toString(), showing.toString());
        saved("STOPPED");
        assertThat(publicList()).containsExactly(showing.toString());
        assertThat(adminStatus(stopped)).isEqualTo("ON_SALE");
        saved("NOW_SHOWING");
        assertThat(publicList()).containsExactly(stopped.toString(), showing.toString());
    }

    private List<String> publicList() {
        var ids = new ArrayList<String>();
        http.get("/api/v1/core/public/showtimes?cinemaId=" + cinema + "&date=" + DAY, Map.of("X-Tenant", tenant.slug()))
                .body().forEach(n -> ids.add(n.path("id").asString()));
        return ids;
    }
}
