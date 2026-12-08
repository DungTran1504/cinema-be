package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

    @Test
    void refreshRotatesAndOldTokenRejected() {
        var t1 = login(tenant.ownerEmail(), PASSWORD);
        var t2 = http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", t1.text("refreshToken")), Map.of());
        assertThat(t2.status()).isEqualTo(200);
        assertThat(t2.text("refreshToken")).isNotEqualTo(t1.text("refreshToken"));
        var again = http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", t1.text("refreshToken")), Map.of());
        assertThat(again.status()).isEqualTo(401);
        assertThat(again.code()).isEqualTo("REFRESH_INVALID");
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
