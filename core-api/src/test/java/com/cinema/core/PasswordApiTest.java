package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class PasswordApiTest extends CoreTestBase {

    static final String NEW_PASSWORD = "mat-khau-moi-1";

    @Autowired
    JwtDecoder jwtDecoder;

    TenantFixture tenant;
    String email;
    UUID staffId;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        email = unique("nv") + "@mayxanh.vn";
        var staff = http.post("/api/v1/core/admin/staff", Map.of("email", email, "name", "Lâm Hà", "password", PASSWORD,
                "roles", List.of("CASHIER"), "cinemaIds", List.of()), TestHttp.bearer(tenant.ownerToken()));
        staffId = UUID.fromString(staff.text("id"));
    }

    private void makeTemporary(UUID userId) {
        OwnerSql.update("update core.user_account set must_change_password = true, temp_password_expires_at = ? where id = ?",
                clock.instant().plus(48, ChronoUnit.HOURS), userId);
    }

    private TestResponse change(String token, String current, String next, String ip) {
        var headers = new HashMap<>(TestHttp.bearer(token));
        headers.put("X-Forwarded-For", ip);
        return http.post("/api/v1/core/me/password", Map.of("currentPassword", current, "newPassword", next), headers);
    }

    private TestResponse change(String token, String current, String next) {
        return change(token, current, next, "198.51.100.1");
    }

    private TestResponse refresh(TestResponse session) {
        return http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", session.text("refreshToken")), Map.of());
    }

    private int cinemas(TestResponse session) {
        return http.get("/api/v1/core/admin/cinemas", TestHttp.bearer(session.text("accessToken"))).status();
    }

    private void assertMustChange(TestResponse session) {
        assertThat(session.status()).isEqualTo(200);
        var user = session.body().path("user");
        assertThat(user.path("mustChangePassword").asBoolean()).isTrue();
        assertThat(user.path("roles").isArray()).isTrue();
        assertThat(user.path("roles")).isEmpty();
        assertThat(jwtDecoder.decode(session.text("accessToken")).getClaimAsStringList("roles")).isEmpty();
        assertThat(cinemas(session)).isEqualTo(403);
    }

    private long liveSessions() {
        return OwnerSql.count("select count(*) from core.refresh_token where user_id = ? and revoked_at is null", staffId);
    }

    @Test
    void tempPasswordLoginHasNoRoles() {
        makeTemporary(staffId);
        assertMustChange(login(email, PASSWORD));
    }

    @Test
    void changePasswordGivesRolesBack() {
        makeTemporary(staffId);
        var changed = change(login(email, PASSWORD).text("accessToken"), PASSWORD, NEW_PASSWORD);
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.headers().getCacheControl()).isEqualTo("no-store");
        assertThat(changed.body().path("expiresIn").asLong()).isEqualTo(900L);
        assertThat(changed.body().path("user").path("mustChangePassword").asBoolean(true)).isFalse();
        assertThat(changed.body().path("user").path("roles").path(0).asString()).isEqualTo("CASHIER");
        assertThat(cinemas(changed)).isEqualTo(200);
        assertThat(refresh(changed).status()).isEqualTo(200);

        assertThat(login(email, PASSWORD).code()).isEqualTo("INVALID_CREDENTIALS");
        // Hạn 48 giờ của mật khẩu tạm không được dính sang mật khẩu mới.
        clock.advance(49, ChronoUnit.HOURS);
        assertThat(login(email, NEW_PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void changePasswordRevokesOtherSessions() {
        var mine = login(email, PASSWORD);
        var other = login(email, PASSWORD);
        var otherAfterRefresh = refresh(other);
        var changed = change(mine.text("accessToken"), PASSWORD, NEW_PASSWORD);
        assertThat(changed.status()).isEqualTo(200);
        // `other` vừa xoay nên còn trong thời gian ân hạn: cũng phải chết theo.
        for (var old : List.of(mine, other, otherAfterRefresh)) {
            assertThat(refresh(old).code()).isEqualTo("REFRESH_INVALID");
        }
        assertThat(refresh(changed).status()).isEqualTo(200);
    }

    @Test
    void wrongCurrentPasswordIs400ThenThrottled() {
        String ip = "198.51.100.2";
        String token = login(email, PASSWORD).text("accessToken");
        for (String wrong : List.of("sai-mat-khau", "", PASSWORD + " ", "x".repeat(100), "sai-lan-nam")) {
            var r = change(token, wrong, NEW_PASSWORD, ip);
            assertThat(r.status()).isEqualTo(400);
            assertThat(r.code()).isEqualTo("WRONG_PASSWORD");
        }
        assertThat(change(token, PASSWORD, NEW_PASSWORD, ip).status()).isEqualTo(429);
        assertThat(change(token, PASSWORD, NEW_PASSWORD, "198.51.100.3").status()).isEqualTo(200);
    }

    @Test
    void newPasswordRules() {
        String token = login(email, PASSWORD).text("accessToken");
        String bytes72 = "ạ".repeat(24);
        for (String bad : List.of("1234567", bytes72 + "a", PASSWORD)) {
            var r = change(token, PASSWORD, bad);
            assertThat(r.status()).isEqualTo(400);
            assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
            assertThat(r.body().path("details").path("fields").path("newPassword").asString()).isNotBlank().doesNotContain(bad);
        }
        assertThat(http.post("/api/v1/core/me/password", Map.of("currentPassword", PASSWORD), TestHttp.bearer(token)).code())
                .isEqualTo("VALIDATION_FAILED");
        assertThat(login(email, PASSWORD).status()).isEqualTo(200);
        assertThat(change(token, PASSWORD, bytes72).status()).isEqualTo(200);
        assertThat(login(email, bytes72).status()).isEqualTo(200);
    }

    @Test
    void expiredTempPasswordIs401() {
        makeTemporary(staffId);
        clock.advance(48 * 3600 - 1, ChronoUnit.SECONDS);
        assertThat(login(email, PASSWORD).status()).isEqualTo(200);
        clock.advance(2, ChronoUnit.SECONDS);
        var expired = login(email, PASSWORD);
        assertThat(expired.status()).isEqualTo(401);
        assertThat(expired.code()).isEqualTo("TEMP_PASSWORD_EXPIRED");
        assertThat(expired.text("message")).isEqualTo("Mật khẩu tạm đã hết hạn. Bạn nhờ chủ rạp cấp lại nhé.");
        assertThat(login(email, "sai-mat-khau").code()).isEqualTo("INVALID_CREDENTIALS");
        // Gõ đúng mà hết hạn thì không tính là lần sai: gõ mấy lần cũng vẫn thấy câu này, không bị chặn.
        for (int i = 0; i < 6; i++) {
            assertThat(login(email, PASSWORD).code()).isEqualTo("TEMP_PASSWORD_EXPIRED");
        }
    }

    /** Chủ rạp không có chủ rạp nào khác để nhờ. */
    @Test
    void expiredOwnerPasswordPointsToPlatform() {
        makeTemporary(UUID.fromString(OwnerSql.string("select id from core.user_account where email = ?", tenant.ownerEmail())));
        clock.advance(49, ChronoUnit.HOURS);
        var expired = login(tenant.ownerEmail(), PASSWORD);
        assertThat(expired.code()).isEqualTo("TEMP_PASSWORD_EXPIRED");
        assertThat(expired.text("message")).isEqualTo("Mật khẩu tạm đã hết hạn. Bạn nhờ chủ nền tảng cấp lại nhé.");
    }

    @Test
    void resumedSessionStillMustChange() {
        makeTemporary(staffId);
        assertMustChange(refresh(login(email, PASSWORD)));
    }

    @Test
    void lockedAccountCannotChangePassword() {
        String token = login(email, PASSWORD).text("accessToken");
        OwnerSql.update("update core.user_account set active = false where id = ?", staffId);
        assertThat(change(token, PASSWORD, NEW_PASSWORD).status()).isEqualTo(401);
        OwnerSql.update("update core.user_account set active = true where id = ?", staffId);
        assertThat(login(email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void changePasswordWhileBeingLockedLeavesNoLiveToken() throws Exception {
        String token = login(email, PASSWORD).text("accessToken");
        var pool = Executors.newSingleThreadExecutor();
        try (var holder = ownerTx(); var lock = holder.prepareStatement(
                "update core.user_account set active = false where id = ?"); var revoke = holder.prepareStatement(
                "update core.refresh_token set revoked_at = now() where user_id = ?")) {
            lock.setObject(1, staffId);
            lock.execute();
            revoke.setObject(1, staffId);
            revoke.execute();
            var changed = pool.submit(() -> change(token, PASSWORD, NEW_PASSWORD));
            awaitLockWaiters(1);
            holder.commit();
            assertThat(changed.get(10, TimeUnit.SECONDS).status()).isEqualTo(401);
            assertThat(liveSessions()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void doubleSubmitChangesOnce() throws Exception {
        String token = login(email, PASSWORD).text("accessToken");
        var both = race("select id from core.user_account where id = ? for update", staffId,
                () -> change(token, PASSWORD, NEW_PASSWORD), () -> change(token, PASSWORD, NEW_PASSWORD));
        assertThat(both).extracting(TestResponse::status).containsExactlyInAnyOrder(200, 400);
        assertThat(liveSessions()).isEqualTo(1);
    }

    @Test
    void platformAdminMustChangeToo() {
        UUID admin = UUID.randomUUID();
        String adminEmail = unique("nen-tang") + "@cinema.local";
        OwnerSql.update("""
                insert into core.user_account (id, email, name, password_hash, roles)
                select ?, ?, 'Chủ nền tảng 2', password_hash, '{PLATFORM_ADMIN}' from core.user_account where id = ?""", admin, adminEmail, staffId);
        makeTemporary(admin);
        var temp = login(adminEmail, PASSWORD);
        assertThat(http.get("/api/v1/core/platform/tenants", TestHttp.bearer(temp.text("accessToken"))).status()).isEqualTo(403);
        var changed = change(temp.text("accessToken"), PASSWORD, NEW_PASSWORD);
        assertThat(changed.status()).isEqualTo(200);
        assertThat(http.get("/api/v1/core/platform/tenants", TestHttp.bearer(changed.text("accessToken"))).status()).isEqualTo(200);
    }

    @Test
    void changePasswordNeedsLogin() {
        assertThat(http.post("/api/v1/core/me/password", Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD), Map.of()).status())
                .isEqualTo(401);
    }
}
