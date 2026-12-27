package com.cinema.core.support;

import com.cinema.testsupport.CinemaContainers;
import com.cinema.testsupport.MutableClock;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestJwt;
import com.cinema.testsupport.TestResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CinemaContainers.class, CoreTestConfig.class})
public abstract class CoreTestBase {

    public static final String PASSWORD = "pw123456";

    @Value("${local.server.port}")
    protected int port;

    @Autowired
    protected RecordingBookingSync bookingSync;

    @Autowired
    protected RecordingPaymockSync paymockSync;

    @Autowired
    protected MutableClock clock;

    protected TestHttp http;
    protected final String platform = TestJwt.platformAdmin();

    @BeforeEach
    void setUpHttp() {
        http = new TestHttp(port);
        clock.setInstant(Instant.now());
        bookingSync.reset();
        paymockSync.reset();
    }

    protected static String unique(String prefix) {
        return prefix + "-" + Long.toString(ThreadLocalRandom.current().nextLong(1L << 40), 36);
    }

    protected TestResponse createTenant(String name, String slug, String ownerEmail) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("slug", slug);
        body.put("ownerEmail", ownerEmail);
        body.put("ownerName", "Chủ rạp");
        body.put("ownerPassword", PASSWORD);
        body.put("brandColor", "#1E6FD9");
        return http.post("/api/v1/core/platform/tenants", body, TestHttp.bearer(platform));
    }

    /** Tạo rạp mới, trả về {tenantId, slug, ownerEmail, ownerToken}. */
    protected TenantFixture newTenant() {
        String slug = unique("rap");
        String email = slug + "@owner.vn";
        TestResponse r = createTenant("Rạp " + slug, slug, email);
        if (r.status() != 201) {
            throw new IllegalStateException("tạo rạp lỗi: " + r.status() + " " + r.body());
        }
        String token = login(email, PASSWORD).text("accessToken");
        return new TenantFixture(UUID.fromString(r.text("id")), slug, email, token);
    }

    protected UUID createCinema(String token, String name) {
        var r = http.post("/api/v1/core/admin/cinemas", Map.of("name", name, "address", "1 Lê Lợi"), TestHttp.bearer(token));
        if (r.status() != 201) {
            throw new IllegalStateException("tạo cụm lỗi: " + r.status() + " " + r.body());
        }
        return UUID.fromString(r.text("id"));
    }

    protected UUID createRoom(String token, UUID cinemaId, Object layout) {
        var r = http.post("/api/v1/core/admin/cinemas/" + cinemaId + "/rooms", Map.of("name", "Phòng 1", "layout", layout),
                TestHttp.bearer(token));
        if (r.status() != 201) {
            throw new IllegalStateException("tạo phòng lỗi: " + r.status() + " " + r.body());
        }
        return UUID.fromString(r.text("id"));
    }

    protected UUID createMovie(String token, String title, int duration) {
        var r = http.post("/api/v1/core/admin/movies", Map.of("title", title, "durationMinutes", duration, "ageRating", "T13",
                "status", "NOW_SHOWING"), TestHttp.bearer(token));
        if (r.status() != 201) {
            throw new IllegalStateException("tạo phim lỗi: " + r.status() + " " + r.body());
        }
        return UUID.fromString(r.text("id"));
    }

    protected TestResponse postShowtime(String token, UUID roomId, UUID movieId, String startsAt) {
        return http.post("/api/v1/core/admin/showtimes", Map.of("roomId", roomId, "movieId", movieId, "startsAt", startsAt,
                "format", "2D", "language", "SUB"), TestHttp.bearer(token));
    }

    protected UUID createShowtime(String token, UUID roomId, UUID movieId, String startsAt) {
        var r = postShowtime(token, roomId, movieId, startsAt);
        if (r.status() != 201) {
            throw new IllegalStateException("tạo suất lỗi: " + r.status() + " " + r.body());
        }
        return UUID.fromString(r.text("id"));
    }

    protected TestResponse open(String token, UUID... ids) {
        return http.post("/api/v1/core/admin/showtimes/open", Map.of("ids", java.util.List.of(ids)), TestHttp.bearer(token));
    }

    protected static String jwt(TenantFixture t, String role, UUID... cinemas) {
        return TestJwt.issue(UUID.randomUUID(), t.id(), java.util.List.of(role), java.util.List.of(cinemas));
    }

    protected TestResponse login(String email, String password) {
        return http.post("/api/v1/core/auth/login", Map.of("email", email, "password", password), Map.of());
    }

    /** Kết nối của owner, chưa commit, để test tự giữ khóa. */
    protected static Connection ownerTx() throws SQLException {
        Connection c = DriverManager.getConnection(CinemaContainers.jdbcUrl(), "cinema_owner", "owner");
        c.setAutoCommit(false);
        return c;
    }

    /** Giữ khóa dòng `sql` chọn, chờ cả hai lời gọi cùng kẹt rồi thả: chúng chạy sát nhau, không phụ thuộc may rủi. */
    protected static List<TestResponse> race(String sql, UUID id, Callable<TestResponse> one, Callable<TestResponse> two) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try (var holder = ownerTx(); var lock = holder.prepareStatement(sql)) {
            lock.setObject(1, id);
            lock.execute();
            var a = pool.submit(one);
            var b = pool.submit(two);
            awaitLockWaiters(2);
            holder.commit();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    /** Như race, nhưng `first` chắc chắn giành được khóa trước `second`. */
    protected static List<TestResponse> inOrder(String sql, UUID id, Callable<TestResponse> first, Callable<TestResponse> second)
            throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try (var holder = ownerTx(); var lock = holder.prepareStatement(sql)) {
            lock.setObject(1, id);
            lock.execute();
            var a = pool.submit(first);
            awaitLockWaiters(1);
            var b = pool.submit(second);
            awaitLockWaiters(2);
            holder.commit();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    /** Chờ tới khi đủ số kết nối của core-api kẹt khóa. */
    protected static void awaitLockWaiters(int expected) {
        awaitLockWaiters(expected, () -> false);
    }

    /** Lời gọi kia hoặc chạy xong, hoặc đang kẹt khóa: từ đây nó không chen thêm được bước nào. */
    protected static void awaitDoneOrLockWaiter(Future<?> other) {
        awaitLockWaiters(1, other::isDone);
    }

    /** Dùng superuser vì role thường không thấy wait_event của role khác. */
    private static void awaitLockWaiters(int expected, BooleanSupplier enough) {
        var pg = CinemaContainers.POSTGRES;
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
             var ps = c.prepareStatement(
                     "select count(*) from pg_stat_activity where usename = 'core_app' and wait_event_type = 'Lock'")) {
            while (!enough.getAsBoolean()) {
                try (var rs = ps.executeQuery()) {
                    rs.next();
                    if (rs.getInt(1) >= expected) {
                        return;
                    }
                }
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("không thấy " + expected + " kết nối kẹt khóa sau 5 giây");
                }
                Thread.sleep(20);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public record TenantFixture(UUID id, String slug, String ownerEmail, String ownerToken) {
    }
}
