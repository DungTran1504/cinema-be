package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.core.sync.InventoryPayload;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ShowtimeApiTest extends CoreTestBase {

    TenantFixture tenant;
    UUID cinema;
    UUID room;
    UUID movie128;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        cinema = createCinema(tenant.ownerToken(), "Cụm 1");
        room = createRoom(tenant.ownerToken(), cinema, Layouts.withBroken(Layouts.twoBySix(), "A6"));
        http.put("/api/v1/core/admin/cinemas/" + cinema + "/prices", Map.of("NORMAL", 75000, "VIP", 95000, "COUPLE", 180000),
                TestHttp.bearer(tenant.ownerToken()));
        movie128 = createMovie(tenant.ownerToken(), "Hành Tinh Cuối Cùng", 128);
    }

    private String status(UUID id) {
        var list = http.get("/api/v1/core/admin/showtimes?cinemaId=" + cinema + "&date=2030-12-12", TestHttp.bearer(tenant.ownerToken()));
        for (var n : list.body()) {
            if (n.path("id").asString().equals(id.toString())) {
                return n.path("status").asString();
            }
        }
        return null;
    }

    @Test
    void createCopiesDefaultPricesAndComputesEnd() {
        var r = postShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().path("prices").path("VIP").asLong()).isEqualTo(95000L);
        assertThat(r.text("endsAt")).isEqualTo("2030-12-12T14:53:00Z");
        assertThat(r.text("status")).isEqualTo("DRAFT");
    }

    @Test
    void overlappingShowtimeInSameRoomIs409() {
        createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        UUID movie98 = createMovie(tenant.ownerToken(), "Bóng Đêm Thứ Bảy", 98);
        var r = postShowtime(tenant.ownerToken(), room, movie98, "2030-12-12T21:30:00+07:00");
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("SHOWTIME_OVERLAP");
    }

    @Test
    void openSendsMovieSnapshot() {
        var m = http.post("/api/v1/core/admin/movies", Map.of("title", "Phim Có Poster", "durationMinutes", 98, "ageRating", "T13",
                "status", "NOW_SHOWING", "posterUrl", "https://img.example.com/htcc.jpg"), TestHttp.bearer(tenant.ownerToken()));
        assertThat(m.status()).isEqualTo(201);
        UUID id = createShowtime(tenant.ownerToken(), room, UUID.fromString(m.text("id")), "2030-12-12T19:30:00+07:00");
        open(tenant.ownerToken(), id);
        InventoryPayload p = bookingSync.inventory(id);
        var pub = http.get("/api/v1/core/public/showtimes/" + id, Map.of("X-Tenant", tenant.slug()));
        assertThat(p.format()).isEqualTo(pub.text("format"));
        assertThat(p.language()).isEqualTo(pub.text("language"));
        assertThat(p.ageRating()).isEqualTo("T13");
        assertThat(p.posterUrl()).isEqualTo("https://img.example.com/htcc.jpg");
    }

    @Test
    void openSendsInventoryWithBlockedBrokenSeatsAndPrices() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        var r = open(tenant.ownerToken(), id);
        assertThat(r.body().get(0).path("ok").asBoolean()).isTrue();
        InventoryPayload p = bookingSync.inventory(id);
        assertThat(p.seats()).hasSize(9);
        assertThat(p.seats()).filteredOn(InventoryPayload.InventorySeat::blocked).extracting(InventoryPayload.InventorySeat::label)
                .containsExactly("A6");
        assertThat(p.seats()).filteredOn(s -> s.label().equals("B1")).extracting(InventoryPayload.InventorySeat::price).containsExactly(180000L);
        assertThat(Duration.between(p.startsAt(), p.salesCloseAt())).isEqualTo(Duration.ofMinutes(15));
        assertThat(p.movieTitle()).isEqualTo("Hành Tinh Cuối Cùng");
        assertThat(p.rows()).isEqualTo(2);
        assertThat(p.rowLabels()).containsExactly("A", "B");
        assertThat(p.seats()).filteredOn(s -> s.label().equals("B2")).extracting(InventoryPayload.InventorySeat::col, InventoryPayload.InventorySeat::span)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(2, 2));
        assertThat(status(id)).isEqualTo("ON_SALE");
    }

    @Test
    void openTwiceIsIdempotent() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        open(tenant.ownerToken(), id);
        assertThat(open(tenant.ownerToken(), id).body().get(0).path("ok").asBoolean()).isTrue();
    }

    @Test
    void bookingFailureKeepsDraft() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        bookingSync.failNext();
        var r = open(tenant.ownerToken(), id);
        assertThat(r.body().get(0).path("ok").asBoolean()).isFalse();
        assertThat(r.body().get(0).path("code").asString()).isEqualTo("SYNC_FAILED");
        assertThat(status(id)).isEqualTo("DRAFT");
    }

    @Test
    void editOnSaleShowtimeIs409() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        open(tenant.ownerToken(), id);
        var r = http.put("/api/v1/core/admin/showtimes/" + id, Map.of("roomId", room, "movieId", movie128,
                "startsAt", "2030-12-12T20:00:00+07:00", "format", "2D", "language", "SUB"), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.code()).isEqualTo("SHOWTIME_NOT_DRAFT");
    }

    @Test
    void cancelWithTicketsPropagates409() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        open(tenant.ownerToken(), id);
        bookingSync.cancelReturns("HAS_TICKETS");
        var r = http.post("/api/v1/core/admin/showtimes/" + id + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("HAS_TICKETS");
        assertThat(status(id)).isEqualTo("ON_SALE");
    }

    /** Mở bán mất phản hồi: booking đã bán, core còn nháp. Hủy nháp phải đóng luôn bên booking. */
    @Test
    void cancelDraftClosesInventoryLeftByLostOpen() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        bookingSync.loseNextReply();
        assertThat(open(tenant.ownerToken(), id).body().get(0).path("code").asString()).isEqualTo("SYNC_FAILED");
        assertThat(bookingSync.inventory(id)).isNotNull();
        assertThat(status(id)).isEqualTo("DRAFT");
        var r = http.post("/api/v1/core/admin/showtimes/" + id + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(bookingSync.cancelled()).containsExactly(id);
        assertThat(status(id)).isEqualTo("CANCELLED");
    }

    @Test
    void cancelDraftNeverOpenedIgnoresNotFoundFromBooking() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        bookingSync.cancelReturns("NOT_FOUND");
        var r = http.post("/api/v1/core/admin/showtimes/" + id + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(status(id)).isEqualTo("CANCELLED");
    }

    @Test
    void cancelDraftKeepsDraftWhenBookingDown() {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        bookingSync.failNext();
        var r = http.post("/api/v1/core/admin/showtimes/" + id + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.code()).isEqualTo("SYNC_FAILED");
        assertThat(status(id)).isEqualTo("DRAFT");
    }

    @Test
    void copyDaySkipsOverlaps() {
        createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T10:00:00+07:00");
        createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        createShowtime(tenant.ownerToken(), room, movie128, "2030-12-13T20:00:00+07:00");
        var r = http.post("/api/v1/core/admin/showtimes/copy", Map.of("cinemaId", cinema, "fromDate", "2030-12-12", "toDate", "2030-12-13"),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        int created = 0;
        int overlap = 0;
        for (var n : r.body()) {
            if (!n.path("newId").isMissingNode() && !n.path("newId").isNull()) {
                created++;
            }
            if ("SHOWTIME_OVERLAP".equals(n.path("code").asString())) {
                overlap++;
            }
        }
        assertThat(created).isEqualTo(1);
        assertThat(overlap).isEqualTo(1);
    }

    @Test
    void copyWithoutDatesIs400NotServerError() {
        var r = http.post("/api/v1/core/admin/showtimes/copy", Map.of("cinemaId", cinema), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.text("code")).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void openWithZeroPriceIsRejected() {
        var created = http.post("/api/v1/core/admin/showtimes", Map.of("roomId", room, "movieId", movie128,
                "startsAt", "2030-12-12T19:30:00+07:00", "format", "2D", "language", "SUB", "prices", Map.of("COUPLE", 0)),
                TestHttp.bearer(tenant.ownerToken()));
        UUID id = UUID.fromString(created.text("id"));
        var r = open(tenant.ownerToken(), id);
        assertThat(r.body().get(0).path("ok").asBoolean()).isFalse();
        assertThat(r.body().get(0).path("code").asString()).isEqualTo("PRICE_MISSING");
        assertThat(bookingSync.inventory(id)).isNull();
        assertThat(status(id)).isEqualTo("DRAFT");
    }

    private String publicStartsAt(UUID id) {
        return http.get("/api/v1/core/public/showtimes/" + id, Map.of("X-Tenant", tenant.slug())).text("startsAt");
    }

    @Test
    void updateDoesNotOverwriteShowtimeOpenedMeanwhile() throws Exception {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        var pool = Executors.newSingleThreadExecutor();
        try {
            var edited = new CompletableFuture<TestResponse>();
            bookingSync.beforeOpen(() -> {
                edited.completeAsync(() -> http.put("/api/v1/core/admin/showtimes/" + id, Map.of("roomId", room, "movieId", movie128,
                        "startsAt", "2030-12-12T20:00:00+07:00", "format", "2D", "language", "SUB"),
                        TestHttp.bearer(tenant.ownerToken())), pool);
                awaitLockWaiters(1);
            });
            assertThat(open(tenant.ownerToken(), id).body().get(0).path("ok").asBoolean()).isTrue();
            var r = edited.get(10, TimeUnit.SECONDS);
            assertThat(r.status()).isEqualTo(409);
            assertThat(r.code()).isEqualTo("SHOWTIME_NOT_DRAFT");
            assertThat(publicStartsAt(id)).isEqualTo("2030-12-12T12:30:00Z");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void openUsesShowtimeEditedMeanwhile() throws Exception {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        var pool = Executors.newSingleThreadExecutor();
        try (var editor = ownerTx(); var ps = editor.prepareStatement("""
                update core.showtime set starts_at = starts_at + interval '30 minutes', ends_at = ends_at + interval '30 minutes',
                                         sales_close_at = sales_close_at + interval '30 minutes' where id = ?""")) {
            ps.setObject(1, id);
            assertThat(ps.executeUpdate()).isEqualTo(1);
            var opened = pool.submit(() -> open(tenant.ownerToken(), id));
            awaitLockWaiters(1);
            editor.commit();
            assertThat(opened.get(10, TimeUnit.SECONDS).body().get(0).path("ok").asBoolean()).isTrue();
            assertThat(bookingSync.inventory(id).startsAt()).isEqualTo(Instant.parse("2030-12-12T13:00:00Z"));
            assertThat(publicStartsAt(id)).isEqualTo("2030-12-12T13:00:00Z");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void openWaitsForRoomBeingEdited() throws Exception {
        UUID id = createShowtime(tenant.ownerToken(), room, movie128, "2030-12-12T19:30:00+07:00");
        var pool = Executors.newSingleThreadExecutor();
        try (var editor = ownerTx();
             var head = editor.prepareStatement(
                     "update core.room set name = 'Phòng Mới', rows = 1, cols = 3, row_labels = '{C}' where id = ?");
             var clear = editor.prepareStatement("delete from core.seat where room_id = ?");
             var add = editor.prepareStatement("""
                     insert into core.seat (id, tenant_id, room_id, row_idx, col_idx, col_span, seat_type, label)
                     values (gen_random_uuid(), ?, ?, 0, 1, 1, 'NORMAL', 'C1')""")) {
            head.setObject(1, room);
            assertThat(head.executeUpdate()).isEqualTo(1);
            clear.setObject(1, room);
            assertThat(clear.executeUpdate()).isEqualTo(9);
            add.setObject(1, tenant.id());
            add.setObject(2, room);
            add.executeUpdate();
            var opened = pool.submit(() -> open(tenant.ownerToken(), id));
            awaitLockWaiters(1);
            editor.commit();
            assertThat(opened.get(10, TimeUnit.SECONDS).body().get(0).path("ok").asBoolean()).isTrue();
            InventoryPayload p = bookingSync.inventory(id);
            assertThat(p.seats()).extracting(InventoryPayload.InventorySeat::label).containsExactly("C1");
            assertThat(p.rows()).isEqualTo(1);
            assertThat(p.cols()).isEqualTo(3);
            assertThat(p.rowLabels()).containsExactly("C");
            assertThat(p.roomName()).isEqualTo("Phòng Mới");
        } finally {
            pool.shutdownNow();
        }
    }
}
