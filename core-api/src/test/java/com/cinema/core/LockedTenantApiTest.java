package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.tenant.TenantStatus;
import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;

/** Rạp bị khóa: trang quản trị chỉ còn xem, trang khách báo ngưng bán, nhân viên vẫn đăng nhập được. */
class LockedTenantApiTest extends CoreTestBase {

    private static final String ADMIN = "/api/v1/core/admin";
    private static final String LOCKED_MESSAGE = "Rạp đang bị khóa nên chưa làm được việc này. Bạn liên hệ chủ nền tảng nhé.";

    TenantFixture tenant;
    UUID cinema;
    UUID room;
    UUID movie;
    Map<String, String> owner;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        owner = TestHttp.bearer(tenant.ownerToken());
        cinema = createCinema(tenant.ownerToken(), "Cụm 1");
        room = createRoom(tenant.ownerToken(), cinema, Layouts.twoBySix());
        movie = createMovie(tenant.ownerToken(), "Mùa Hè Ở Phố Cũ", 105);
        savePrice(75_000);
    }

    private TestResponse setStatus(String status) {
        return http.patch("/api/v1/core/platform/tenants/" + tenant.id(), Map.of("status", status), TestHttp.bearer(platform));
    }

    private void lock() {
        assertThat(setStatus("LOCKED").status()).isEqualTo(200);
    }

    private TestResponse pub(TenantFixture t, String path) {
        return http.get("/api/v1/core/public" + path, Map.of("X-Tenant", t.slug()));
    }

    private TestResponse savePrice(int normal) {
        return http.put(ADMIN + "/cinemas/" + cinema + "/prices", Map.of("NORMAL", normal, "VIP", 95_000, "COUPLE", 180_000), owner);
    }

    private TestResponse postMovie(TenantFixture t, String title) {
        return http.post(ADMIN + "/movies", Map.of("title", title, "durationMinutes", 100, "ageRating", "T13", "status", "NOW_SHOWING"),
                TestHttp.bearer(t.ownerToken()));
    }

    private long rows(String table) {
        return OwnerSql.count("select count(*) from core." + table + " where tenant_id = ?", tenant.id());
    }

    private static void assertLocked(TestResponse r) {
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("TENANT_LOCKED");
        assertThat(r.text("message")).isEqualTo(LOCKED_MESSAGE);
    }

    @Test
    void publicTenantShowsLockedAndPaused() {
        var before = pub(tenant, "/tenant").body();
        assertThat(before.path("locked").isBoolean()).isTrue();
        assertThat(before.path("locked").asBoolean()).isFalse();
        assertThat(before.path("onlineSalesEnabled").asBoolean()).isTrue();
        lock();
        // Lần đầu slug còn trong bản nhớ 30 giây, lần sau đã hết hạn.
        for (int i = 0; i < 2; i++) {
            var r = pub(tenant, "/tenant");
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.body().path("locked").asBoolean()).isTrue();
            assertThat(r.body().path("onlineSalesEnabled").asBoolean()).isFalse();
            assertThat(r.text("name")).isEqualTo("Rạp " + tenant.slug());
            assertThat(r.text("brandColor")).isEqualTo("#1E6FD9");
            assertThat(pub(tenant, "/movies/" + movie).status()).isEqualTo(200);
            clock.advance(31, ChronoUnit.SECONDS);
        }
    }

    @Test
    void staffCanReadButNotWrite() {
        UUID draft = createShowtime(tenant.ownerToken(), room, movie, "2030-12-12T19:30:00+07:00");
        lock();
        long movies = rows("movie");
        long users = rows("user_account");
        long images = rows("media");

        for (String token : List.of(tenant.ownerToken(), jwt(tenant, "CINEMA_MANAGER", cinema))) {
            assertThat(http.get(ADMIN + "/movies", TestHttp.bearer(token)).body().size()).isEqualTo(1);
            assertThat(http.exchange(HttpMethod.HEAD, ADMIN + "/movies", null, TestHttp.bearer(token)).status()).isEqualTo(200);
            assertLocked(open(token, draft));
        }
        assertLocked(postMovie(tenant, "Phim mới"));
        assertLocked(savePrice(90_000));
        assertLocked(http.post(ADMIN + "/staff", Map.of("email", unique("nv") + "@x.vn", "name", "Lâm Hà", "roles", List.of("CASHIER"),
                "cinemaIds", List.of()), owner));
        assertLocked(http.postMultipart(ADMIN + "/media", "poster.png", "image/png", new byte[1000], owner));
        assertLocked(http.put(ADMIN + "/settings", Map.of("holdMinutes", 5, "maxSeatsPerHold", 2), owner));

        assertThat(rows("movie")).isEqualTo(movies);
        assertThat(rows("user_account")).isEqualTo(users);
        assertThat(rows("media")).isEqualTo(images);
        assertThat(OwnerSql.count("select amount from core.price where cinema_id = ? and seat_type = 'NORMAL'", cinema)).isEqualTo(75_000L);
        assertThat(OwnerSql.count("select hold_minutes from core.tenant where id = ?", tenant.id())).isEqualTo(10L);
        assertThat(OwnerSql.string("select status from core.showtime where id = ?", draft)).isEqualTo("DRAFT");
        assertThat(bookingSync.inventory(draft)).isNull();
    }

    @Test
    void lockTakesEffectForLiveToken() {
        assertThat(postMovie(tenant, "Trước lúc khóa").status()).isEqualTo(201);
        lock();
        assertLocked(postMovie(tenant, "Sau lúc khóa"));
    }

    @Test
    void staffCanStillLoginAndChangePassword() {
        lock();
        clock.advance(31, ChronoUnit.SECONDS);
        var session = login(tenant.ownerEmail(), PASSWORD);
        assertThat(session.status()).isEqualTo(200);
        var changed = http.post("/api/v1/core/me/password", Map.of("currentPassword", PASSWORD, "newPassword", "mat-khau-moi-1"),
                TestHttp.bearer(session.text("accessToken")));
        assertThat(changed.status()).isEqualTo(200);
        assertThat(http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", changed.text("refreshToken")), Map.of()).status())
                .isEqualTo(200);
    }

    @Test
    void platformAdminCanUnlock() {
        lock();
        assertLocked(postMovie(tenant, "Phim mới"));
        assertThat(setStatus("ACTIVE").status()).isEqualTo(200);
        assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(postMovie(tenant, "Phim mới").status()).isEqualTo(201);
        assertThat(pub(tenant, "/tenant").body().path("locked").asBoolean()).isFalse();
        assertThat(pub(tenant, "/tenant").body().path("onlineSalesEnabled").asBoolean()).isTrue();
    }

    @Test
    void otherTenantUnaffected() {
        var other = newTenant();
        lock();
        assertThat(postMovie(other, "Phim rạp khác").status()).isEqualTo(201);
        assertThat(pub(other, "/tenant").body().path("locked").asBoolean()).isFalse();
        assertThat(pub(other, "/tenant").body().path("onlineSalesEnabled").asBoolean()).isTrue();
    }

    /** Khóa không đụng công tắc bán online của chủ rạp: Cài đặt vẫn hiện cờ thật, mở khóa thì như cũ. */
    @Test
    void lockKeepsOnlineSalesSetting() {
        lock();
        assertThat(http.get(ADMIN + "/settings", owner).body().path("onlineSalesEnabled").asBoolean()).isTrue();
        assertThat(bookingSync.last().onlineSalesEnabled()).isTrue();
        setStatus("ACTIVE");
        http.put(ADMIN + "/settings", Map.of("holdMinutes", 10, "maxSeatsPerHold", 8, "onlineSalesEnabled", false), owner);
        lock();
        setStatus("ACTIVE");
        assertThat(pub(tenant, "/tenant").body().path("onlineSalesEnabled").asBoolean()).isFalse();
    }

    /** Lưu cài đặt cũng đẩy trạng thái sang booking: chạy sát sau lệnh khóa thì không được đẩy bản cũ đè lên. */
    @Test
    void settingsSavedWhileLockingLeavesBookingLocked() throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor(); var holder = ownerTx();
             var hold = holder.prepareStatement("select 1 from core.tenant where id = ? for update")) {
            hold.setObject(1, tenant.id());
            hold.execute();
            var locking = pool.submit(() -> setStatus("LOCKED"));
            awaitLockWaiters(1);
            var saving = pool.submit(() -> http.put(ADMIN + "/settings", Map.of("holdMinutes", 12, "maxSeatsPerHold", 8), owner));
            awaitLockWaiters(2);
            holder.commit();
            assertThat(locking.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
            assertThat(saving.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
        }
        assertThat(bookingSync.last().holdMinutes()).isEqualTo(12);
        assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.LOCKED);
    }

    /** core hoàn lại vì không thấy phản hồi, nhưng booking đã nhận: phải đẩy lại bản cũ, nếu không trang ghi đang bán mà không bán được. */
    @ParameterizedTest
    @ValueSource(strings = {"LOCKED", "ACTIVE"})
    void lostReplyLeavesBothSidesOnOldStatus(String wanted) {
        String old = wanted.equals("LOCKED") ? "ACTIVE" : "LOCKED";
        setStatus(old);
        bookingSync.loseNextReply();

        var r = setStatus(wanted);

        assertThat(r.status()).isEqualTo(502);
        assertThat(r.code()).isEqualTo("SYNC_FAILED");
        assertThat(OwnerSql.string("select status from core.tenant where id = ?", tenant.id())).isEqualTo(old);
        assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.valueOf(old));
        assertThat(setStatus(wanted).status()).isEqualTo(200);
        assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.valueOf(wanted));
    }

    /** Khóa rạp chen vào lúc {@code push} đã đọc trạng thái mà chưa đẩy sang booking. */
    private void lockDuring(Callable<TestResponse> push) throws Exception {
        var locking = new AtomicReference<Future<TestResponse>>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            bookingSync.beforeUpsertTenant(() -> {
                locking.set(pool.submit(() -> setStatus("LOCKED")));
                awaitDoneOrLockWaiter(locking.get());
            });
            assertThat(push.call().status()).isEqualTo(200);
            assertThat(locking.get().get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
        }
        assertThat(OwnerSql.string("select status from core.tenant where id = ?", tenant.id())).isEqualTo("LOCKED");
        assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.LOCKED);
    }

    @Test
    void emptyPatchDoesNotUnlockBooking() throws Exception {
        lockDuring(() -> http.patch("/api/v1/core/platform/tenants/" + tenant.id(), Map.of(), TestHttp.bearer(platform)));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void merchantSyncDoesNotUnlockBooking(boolean regenerate) throws Exception {
        lockDuring(() -> http.put("/api/v1/core/platform/tenants/" + tenant.id() + "/merchant", Map.of("regenerateSecret", regenerate),
                TestHttp.bearer(platform)));
    }

    @Test
    void settingsDoNotUnlockBooking() throws Exception {
        lockDuring(() -> http.put(ADMIN + "/settings", Map.of("holdMinutes", 12, "maxSeatsPerHold", 8), owner));
    }
}
