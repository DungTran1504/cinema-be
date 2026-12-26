package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestJwt;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class PriceApiTest extends CoreTestBase {

    static final Map<String, Object> DEFAULTS = Map.of("NORMAL", 75000, "VIP", 95000, "COUPLE", 180000);
    static final Instant T1 = Instant.parse("2030-12-01T02:00:00Z");
    static final Instant T2 = Instant.parse("2030-12-02T03:30:00.123456Z");

    TenantFixture tenant;
    UUID cinema;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        cinema = createCinema(tenant.ownerToken(), "Cụm 1");
    }

    private TestResponse put(String token, Map<String, Object> prices) {
        return http.put("/api/v1/core/admin/cinemas/" + cinema + "/prices", prices, TestHttp.bearer(token));
    }

    private void save(String token, Map<String, Object> prices) {
        assertThat(put(token, prices).status()).isEqualTo(200);
    }

    private TestResponse getBoard(String token) {
        return http.get("/api/v1/core/admin/cinemas/" + cinema + "/price-board", TestHttp.bearer(token));
    }

    private JsonNode board() {
        var r = getBoard(tenant.ownerToken());
        assertThat(r.status()).isEqualTo(200);
        return r.body();
    }

    private static void assertChangedBy(JsonNode board, String name, Instant at) {
        assertThat(board.path("updatedBy").asString("")).isEqualTo(name);
        assertThat(board.path("updatedAt").asString("")).isEqualTo(at.toString());
    }

    private static void assertNeverChanged(JsonNode board) {
        assertThat(board.path("updatedBy").isNull()).isTrue();
        assertThat(board.path("updatedAt").isNull()).isTrue();
    }

    private void assertDifferent(UUID... showtimes) {
        var board = board();
        assertThat(board.path("different")).extracting(n -> n.path("id").asString())
                .containsExactly(List.of(showtimes).stream().map(UUID::toString).toArray(String[]::new));
        assertThat(board.path("differentTotal").asLong(-1)).isEqualTo(showtimes.length);
    }

    private UUID manager(String name) {
        var r = http.post("/api/v1/core/admin/staff", Map.of("email", unique("ql") + "@x.vn", "name", name, "password", PASSWORD,
                "roles", List.of("CINEMA_MANAGER"), "cinemaIds", List.of(cinema)), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(201);
        return UUID.fromString(r.text("id"));
    }

    private String tokenOf(UUID manager) {
        return TestJwt.issue(manager, tenant.id(), List.of("CINEMA_MANAGER"), List.of(cinema));
    }

    private String editorOf(String seatType) {
        return OwnerSql.string("select updated_by from core.price where cinema_id = ? and seat_type = ?", cinema, seatType);
    }

    private UUID ownerId() {
        return (UUID) OwnerSql.single("select id from core.user_account where email = ?", tenant.ownerEmail());
    }

    private UUID room(Map<String, Object> layout) {
        return createRoom(tenant.ownerToken(), cinema, layout);
    }

    private UUID show(UUID room, UUID movie, String startsAt) {
        return createShowtime(tenant.ownerToken(), room, movie, startsAt + ":00+07:00");
    }

    private UUID showWithPrices(UUID room, UUID movie, String startsAt, Map<String, Object> prices) {
        var r = http.post("/api/v1/core/admin/showtimes", Map.of("roomId", room, "movieId", movie, "startsAt", startsAt + ":00+07:00",
                "format", "2D", "language", "SUB", "prices", prices), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(201);
        return UUID.fromString(r.text("id"));
    }

    private void openOk(UUID id) {
        assertThat(open(tenant.ownerToken(), id).body().get(0).path("ok").asBoolean()).isTrue();
    }

    @Test
    void boardShowsWhoChangedLast() {
        var empty = board();
        assertNeverChanged(empty);
        assertThat(empty.path("prices").path("VIP").asLong(-1)).isZero();

        clock.setInstant(T1);
        save(tenant.ownerToken(), DEFAULTS);
        assertChangedBy(board(), "Chủ rạp", T1);

        UUID lamHa = manager("Lâm Hà");
        clock.setInstant(T2);
        save(tokenOf(lamHa), Map.of("NORMAL", 75000, "VIP", 100000));
        var board = board();
        assertChangedBy(board, "Lâm Hà", T2);
        assertThat(board.path("prices").propertyNames()).containsExactly("NORMAL", "VIP", "COUPLE");
        assertThat(board.path("prices").path("VIP").asLong()).isEqualTo(100000L);
        // Gửi kèm loại không đổi thì không nhận là người sửa loại đó.
        assertThat(editorOf("NORMAL")).isEqualTo(ownerId().toString());
        assertThat(editorOf("VIP")).isEqualTo(lamHa.toString());

        assertThat(http.patch("/api/v1/core/admin/staff/" + lamHa, Map.of("active", false), TestHttp.bearer(tenant.ownerToken())).status())
                .isEqualTo(200);
        assertChangedBy(board(), "Lâm Hà", T2);
    }

    @Test
    void savingSamePriceKeepsLastChange() {
        String manager = tokenOf(manager("Lâm Hà"));
        // Loại chưa có giá mà lưu 0 thì giá vẫn như cũ.
        save(manager, Map.of("COUPLE", 0));
        assertNeverChanged(board());

        clock.setInstant(T1);
        save(tenant.ownerToken(), DEFAULTS);
        clock.setInstant(T2);
        save(manager, DEFAULTS);
        assertChangedBy(board(), "Chủ rạp", T1);
        save(manager, Map.of("COUPLE", 0));
        assertChangedBy(board(), "Lâm Hà", T2);
    }

    /** Hai người lưu sát nhau: người sau so với giá người trước vừa ghi, nên chỉ nhận loại mình đổi thật. */
    @Test
    void concurrentSavesOnlyClaimWhatTheyChange() throws Exception {
        save(tenant.ownerToken(), DEFAULTS);
        UUID first = manager("Lâm Hà");
        UUID second = manager("Minh Tú");
        var pool = Executors.newFixedThreadPool(2);
        try (var holder = ownerTx();
             var lock = holder.prepareStatement("select 1 from core.price where cinema_id = ? and seat_type = 'NORMAL' for update")) {
            lock.setObject(1, cinema);
            lock.execute();
            var a = pool.submit(() -> put(tokenOf(first), Map.of("NORMAL", 80000)));
            awaitLockWaiters(1);
            var b = pool.submit(() -> put(tokenOf(second), Map.of("NORMAL", 80000, "VIP", 100000)));
            awaitLockWaiters(2);
            holder.commit();
            assertThat(a.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
            assertThat(b.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(editorOf("NORMAL")).isEqualTo(first.toString());
        assertThat(editorOf("VIP")).isEqualTo(second.toString());
        assertThat(editorOf("COUPLE")).isEqualTo(ownerId().toString());
    }

    @Test
    void boardListsUpcomingShowsWithDifferentPrice() {
        save(tenant.ownerToken(), DEFAULTS);
        UUID vipRoom = room(Layouts.sampleRoom3());
        UUID noVipRoom = room(Layouts.twoBySix());
        UUID movie = createMovie(tenant.ownerToken(), "Hành Tinh Cuối Cùng", 90);
        show(vipRoom, movie, "2030-12-12T10:00");
        UUID draft = show(vipRoom, movie, "2030-12-12T19:30");
        UUID onSale = show(vipRoom, movie, "2030-12-12T14:00");
        openOk(onSale);
        UUID cancelled = show(vipRoom, movie, "2030-12-12T22:00");
        assertThat(http.post("/api/v1/core/admin/showtimes/" + cancelled + "/cancel", Map.of(), TestHttp.bearer(tenant.ownerToken()))
                .status()).isEqualTo(200);
        UUID noVip = show(noVipRoom, movie, "2030-12-12T16:00");
        // Suất 10:00 vừa tới giờ chiếu.
        clock.setInstant(OffsetDateTime.parse("2030-12-12T10:00:00+07:00").toInstant());
        assertDifferent();

        save(tenant.ownerToken(), Map.of("VIP", 100000));
        assertDifferent(onSale, draft);
        var shows = board().path("different");
        assertThat(shows).extracting(n -> n.path("status").asString()).containsExactly("ON_SALE", "DRAFT");
        var first = shows.get(0);
        assertThat(first.path("movieTitle").asString()).isEqualTo("Hành Tinh Cuối Cùng");
        assertThat(first.path("roomName").asString()).isEqualTo("Phòng 1");
        assertThat(first.path("startsAt").asString()).isEqualTo("2030-12-12T07:00:00Z");
        assertThat(first.path("format").asString()).isEqualTo("2D");
        assertThat(first.path("prices").toString()).isEqualTo("{\"NORMAL\":75000,\"VIP\":95000,\"COUPLE\":180000}");

        save(tenant.ownerToken(), Map.of("VIP", 95000, "COUPLE", 200000));
        assertDifferent(onSale, noVip, draft);
    }

    @Test
    void brokenOnlySeatTypeIsIgnored() {
        save(tenant.ownerToken(), DEFAULTS);
        UUID room = room(Layouts.withBroken(Layouts.layout(1, 3, List.of("A"), List.of(Layouts.seat(0, 0, 1, "NORMAL", "A1"),
                Layouts.seat(0, 1, 1, "NORMAL", "A2"), Layouts.seat(0, 2, 1, "VIP", "A3"))), "A3"));
        UUID show = show(room, createMovie(tenant.ownerToken(), "Phim A", 90), "2030-12-12T14:00");
        save(tenant.ownerToken(), Map.of("VIP", 100000));
        assertDifferent();

        save(tenant.ownerToken(), Map.of("NORMAL", 80000));
        assertDifferent(show);
        assertThat(board().path("different").get(0).path("prices").toString()).isEqualTo("{\"NORMAL\":75000}");
    }

    /** Bảng giá chưa đặt loại nào: suất đã có giá là khác, suất cũng chưa có giá thì chưa khác gì. */
    @Test
    void showPricedBeforeBoardIsDifferent() {
        UUID room = room(Layouts.twoBySix());
        UUID movie = createMovie(tenant.ownerToken(), "Phim A", 90);
        UUID priced = showWithPrices(room, movie, "2030-12-12T14:00", Map.of("COUPLE", 180000));
        UUID unpriced = show(room, movie, "2030-12-12T19:00");
        assertDifferent(priced);

        save(tenant.ownerToken(), Map.of("COUPLE", 180000));
        assertDifferent(unpriced);
    }

    @Test
    void boardListsFirstTwentyAndCountsAll() {
        UUID room = room(Layouts.twoBySix());
        UUID movie = createMovie(tenant.ownerToken(), "Phim A", 90);
        for (int day = 22; day >= 1; day--) {
            show(room, movie, "2031-01-%02dT14:00".formatted(day));
        }
        save(tenant.ownerToken(), DEFAULTS);
        var board = board();
        assertThat(board.path("differentTotal").asLong()).isEqualTo(22L);
        assertThat(board.path("different")).hasSize(20);
        assertThat(board.path("different").get(0).path("startsAt").asString()).isEqualTo("2031-01-01T07:00:00Z");
        assertThat(board.path("different").get(19).path("startsAt").asString()).isEqualTo("2031-01-20T07:00:00Z");
    }

    @Test
    void boardIsScopedToCinema() {
        UUID other = createCinema(tenant.ownerToken(), "Cụm 2");
        http.put("/api/v1/core/admin/cinemas/" + other + "/prices", DEFAULTS, TestHttp.bearer(tenant.ownerToken()));
        show(createRoom(tenant.ownerToken(), other, Layouts.twoBySix()), createMovie(tenant.ownerToken(), "Phim A", 90), "2030-12-12T14:00");
        assertNeverChanged(board());
        assertDifferent();

        assertThat(getBoard(jwt(tenant, "CINEMA_MANAGER", cinema)).status()).isEqualTo(200);
        for (String token : List.of(jwt(tenant, "CINEMA_MANAGER", other), jwt(tenant, "CASHIER", cinema), jwt(tenant, "TICKET_CHECKER", cinema))) {
            var r = getBoard(token);
            assertThat(r.status()).isEqualTo(403);
            assertThat(r.code()).isEqualTo("FORBIDDEN");
        }
    }

    @Test
    void tooHighPriceRejected() {
        save(tenant.ownerToken(), Map.of("NORMAL", 75000, "VIP", 10_000_000));
        var r = put(tenant.ownerToken(), Map.of("NORMAL", 80000, "VIP", 10_000_001));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(r.body().path("details").path("fields").propertyNames()).containsExactly("VIP");
        assertThat(board().path("prices").toString()).isEqualTo("{\"NORMAL\":75000,\"VIP\":10000000,\"COUPLE\":0}");
    }
}
