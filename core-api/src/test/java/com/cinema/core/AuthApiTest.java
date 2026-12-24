package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cinema.common.crypto.Hashes;
import com.cinema.core.auth.AuthService;
import com.cinema.core.support.CoreTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class AuthApiTest extends CoreTestBase {

    @Autowired
    JwtDecoder jwtDecoder;

    TenantFixture tenant;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
    }

    @Test
    void loginReturnsJwtWithTenantAndRoles() {
        var t = login(tenant.ownerEmail(), PASSWORD);
        assertThat(t.status()).isEqualTo(200);
        var jwt = jwtDecoder.decode(t.text("accessToken"));
        assertThat(jwt.getClaimAsString("tid")).isEqualTo(tenant.id().toString());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("TENANT_OWNER");
        assertThat(t.body().path("expiresIn").asLong()).isEqualTo(900L);
        assertThat(t.body().path("user").path("tenantId").asString()).isEqualTo(tenant.id().toString());
    }

    @Test
    void emailIsCaseInsensitive() {
        assertThat(login(tenant.ownerEmail().toUpperCase(), PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void wrongPasswordIs401() {
        var r = login(tenant.ownerEmail(), "sai-mat-khau");
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.code()).isEqualTo("INVALID_CREDENTIALS");
    }

    private TestResponse refresh(String refreshToken) {
        return http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", refreshToken), Map.of());
    }

    private TestResponse logout(String refreshToken) {
        return http.post("/api/v1/core/auth/logout", Map.of("refreshToken", refreshToken), Map.of());
    }

    private static UUID userId(TestResponse login) {
        return UUID.fromString(login.body().path("user").path("id").asString());
    }

    private static void lockToken(Connection c, String refreshToken) throws SQLException {
        try (var ps = c.prepareStatement("select id from core.refresh_token where token_hash = ? for update")) {
            ps.setString(1, Hashes.sha256Hex(refreshToken));
            ps.execute();
        }
    }

    @Test
    void refreshAgainWithinGraceGivesAnotherToken() {
        String a = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        var b = refresh(a);
        var c = refresh(a);
        assertThat(b.status()).isEqualTo(200);
        assertThat(c.status()).isEqualTo(200);
        assertThat(b.text("refreshToken")).isNotEqualTo(a).isNotEqualTo(c.text("refreshToken"));
        assertThat(refresh(b.text("refreshToken")).status()).isEqualTo(200);
        assertThat(refresh(c.text("refreshToken")).status()).isEqualTo(200);
    }

    @Test
    void reuseAfterGraceRevokesWholeSession() {
        var first = login(tenant.ownerEmail(), PASSWORD);
        String a = first.text("refreshToken");
        String otherSession = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        String b = refresh(a).text("refreshToken");
        OwnerSql.update("""
                update core.refresh_token set rotated_at = rotated_at - interval '21 seconds'
                where rotated_at is not null and user_id = ?""", userId(first));

        var log = new ListAppender<ILoggingEvent>();
        var logger = (Logger) LoggerFactory.getLogger(AuthService.class);
        log.start();
        logger.addAppender(log);
        TestResponse reused;
        try {
            reused = refresh(a);
        } finally {
            logger.detachAppender(log);
        }
        assertThat(reused.status()).isEqualTo(401);
        assertThat(reused.code()).isEqualTo("REFRESH_INVALID");
        var afterReuse = refresh(b);
        assertThat(afterReuse.status()).isEqualTo(401);
        assertThat(afterReuse.code()).isEqualTo("REFRESH_INVALID");
        assertThat(refresh(otherSession).status()).isEqualTo(200);

        String family = OwnerSql.string("select family_id from core.refresh_token where token_hash = ?", Hashes.sha256Hex(a));
        assertThat(log.list).singleElement().satisfies(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getFormattedMessage()).contains(userId(first).toString(), family).doesNotContain(a, Hashes.sha256Hex(a));
        });
    }

    @Test
    void logoutWithinGraceKillsSession() {
        String a = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        String b = refresh(a).text("refreshToken");
        assertThat(logout(b).status()).isEqualTo(204);
        assertThat(refresh(a).status()).isEqualTo(401);

        String a2 = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        String b2 = refresh(a2).text("refreshToken");
        assertThat(logout(a2).status()).isEqualTo(204);
        assertThat(refresh(b2).status()).isEqualTo(401);
    }

    @Test
    void graceDoesNotReviveLockedStaff() {
        String email = unique("nv") + "@mayxanh.vn";
        var staff = http.post("/api/v1/core/admin/staff", Map.of("email", email, "name", "Nhân viên", "password", PASSWORD,
                "roles", List.of("CASHIER"), "cinemaIds", List.of()), TestHttp.bearer(tenant.ownerToken()));
        String a = login(email, PASSWORD).text("refreshToken");
        assertThat(refresh(a).status()).isEqualTo(200);
        assertThat(http.patch("/api/v1/core/admin/staff/" + staff.text("id"), Map.of("active", false),
                TestHttp.bearer(tenant.ownerToken())).status()).isEqualTo(200);
        assertThat(refresh(a).status()).isEqualTo(401);
    }

    @Test
    void lockedAccountCannotUseLiveToken() {
        var login = login(tenant.ownerEmail(), PASSWORD);
        OwnerSql.update("update core.user_account set active = false where id = ?", userId(login));
        assertThat(refresh(login.text("refreshToken")).code()).isEqualTo("REFRESH_INVALID");
    }

    @Test
    void concurrentRefreshBothSucceed() throws Exception {
        String a = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        var pool = Executors.newFixedThreadPool(2);
        try (var holder = ownerTx()) {
            lockToken(holder, a);
            var first = pool.submit(() -> refresh(a));
            var second = pool.submit(() -> refresh(a));
            awaitLockWaiters(2);
            holder.commit();
            assertThat(first.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
            assertThat(second.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void logoutDuringRefreshLeavesNoLiveToken() throws Exception {
        String a = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        var pool = Executors.newFixedThreadPool(2);
        try (var holder = ownerTx()) {
            lockToken(holder, a);
            var refreshed = pool.submit(() -> refresh(a));
            awaitLockWaiters(1);
            var loggedOut = pool.submit(() -> logout(a));
            awaitLockWaiters(2);
            holder.commit();
            String b = refreshed.get(10, TimeUnit.SECONDS).text("refreshToken");
            assertThat(loggedOut.get(10, TimeUnit.SECONDS).status()).isEqualTo(204);
            assertThat(refresh(b).status()).isEqualTo(401);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void refreshDuringLogoutIsRejected() throws Exception {
        String a = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        var pool = Executors.newFixedThreadPool(2);
        try (var holder = ownerTx()) {
            lockToken(holder, a);
            var loggedOut = pool.submit(() -> logout(a));
            awaitLockWaiters(1);
            var refreshed = pool.submit(() -> refresh(a));
            awaitLockWaiters(2);
            holder.commit();
            assertThat(loggedOut.get(10, TimeUnit.SECONDS).status()).isEqualTo(204);
            assertThat(refreshed.get(10, TimeUnit.SECONDS).status()).isEqualTo(401);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void expiredTokenIsRejected() {
        String a = login(tenant.ownerEmail(), PASSWORD).text("refreshToken");
        OwnerSql.update("update core.refresh_token set expires_at = expires_at - interval '7 days' where token_hash = ?", Hashes.sha256Hex(a));
        assertThat(refresh(a).code()).isEqualTo("REFRESH_INVALID");
        assertThat(refresh("khong-co-token-nay").code()).isEqualTo("REFRESH_INVALID");
    }

    @Test
    void failedRefreshKeepsOldToken() {
        var login = login(tenant.ownerEmail(), PASSWORD);
        String a = login.text("refreshToken");
        // Phần tử null làm bước cấp JWT ném NullPointerException, sau khi token đã xoay.
        OwnerSql.update("update core.user_account set cinema_ids = '{null}' where id = ?", userId(login));
        assertThat(refresh(a).status()).isNotEqualTo(200);
        assertThat(OwnerSql.single("select revoked_at from core.refresh_token where token_hash = ?", Hashes.sha256Hex(a))).isNull();
        OwnerSql.update("update core.user_account set cinema_ids = '{}' where id = ?", userId(login));
        assertThat(refresh(a).status()).isEqualTo(200);
    }

    @Test
    void platformAdminCanRefreshAndLogout() {
        var refreshed = refresh(login("admin@cinema.local", "admin12345").text("refreshToken"));
        assertThat(refreshed.status()).isEqualTo(200);
        assertThat(logout(refreshed.text("refreshToken")).status()).isEqualTo(204);
        assertThat(refresh(refreshed.text("refreshToken")).status()).isEqualTo(401);
    }

    @Test
    void logoutRevokesRefreshToken() {
        var t = login(tenant.ownerEmail(), PASSWORD);
        assertThat(http.post("/api/v1/core/auth/logout", Map.of("refreshToken", t.text("refreshToken")), Map.of()).status()).isEqualTo(204);
        assertThat(http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", t.text("refreshToken")), Map.of()).status()).isEqualTo(401);
    }

    @Test
    void bootstrapPlatformAdminCanLogin() {
        var r = login("admin@cinema.local", "admin12345");
        assertThat(r.status()).isEqualTo(200);
        assertThat(jwtDecoder.decode(r.text("accessToken")).getClaimAsStringList("roles")).containsExactly("PLATFORM_ADMIN");
    }

    private com.cinema.testsupport.TestResponse loginFrom(String email, String password, String ip) {
        return http.post("/api/v1/core/auth/login", Map.of("email", email, "password", password), Map.of("X-Forwarded-For", ip));
    }

    @Test
    void repeatedWrongPasswordsAreThrottledPerEmailAndIp() {
        for (int i = 0; i < 5; i++) {
            assertThat(loginFrom(tenant.ownerEmail(), "sai-mat-khau", "203.0.113.7").status()).isEqualTo(401);
        }
        var blocked = loginFrom(tenant.ownerEmail(), PASSWORD, "203.0.113.7");
        assertThat(blocked.status()).isEqualTo(429);
        assertThat(blocked.code()).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(loginFrom(tenant.ownerEmail(), PASSWORD, "203.0.113.8").status()).isEqualTo(200);
        com.cinema.testsupport.OwnerSql.update("update core.login_failure set at = at - interval '16 minutes' where ip = ?", "203.0.113.7");
        assertThat(loginFrom(tenant.ownerEmail(), PASSWORD, "203.0.113.7").status()).isEqualTo(200);
    }

    @Test
    void manyEmailsFromOneIpAreThrottled() {
        for (int i = 0; i < 30; i++) {
            assertThat(loginFrom("khong-co-" + i + "@example.com", "x", "203.0.113.9").status()).isEqualTo(401);
        }
        assertThat(loginFrom(tenant.ownerEmail(), PASSWORD, "203.0.113.9").status()).isEqualTo(429);
    }
}
