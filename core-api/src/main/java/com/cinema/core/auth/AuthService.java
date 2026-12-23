package com.cinema.core.auth;

import com.cinema.common.crypto.Hashes;
import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    public static final Duration REFRESH_TTL = Duration.ofDays(7);
    /** Token vừa xoay còn dùng lại được: F5 liên tiếp hay hai tab cùng làm mới không mất phiên. */
    public static final Duration REFRESH_GRACE = Duration.ofSeconds(20);

    private record RefreshRow(UUID id, UUID familyId, Instant expiresAt, Instant revokedAt, Instant rotatedAt) {
    }

    private final UserAccounts users;
    private final JdbcClient jdbc;
    private final JwtIssuer issuer;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final LoginThrottle throttle;

    public AuthService(UserAccounts users, JdbcClient jdbc, JwtIssuer issuer, PasswordEncoder passwords, Clock clock,
                       LoginThrottle throttle) {
        this.users = users;
        this.jdbc = jdbc;
        this.issuer = issuer;
        this.passwords = passwords;
        this.clock = clock;
        this.throttle = throttle;
    }

    @Transactional
    public TokenResponse login(String email, String password, String ip) {
        String key = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        throttle.check(key, ip);
        var user = users.byEmail(email == null ? "" : email)
                .filter(UserAccounts.UserRow::active)
                .filter(u -> password != null && passwords.matches(password, u.passwordHash()));
        if (user.isEmpty()) {
            throttle.failed(key, ip);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng");
        }
        throttle.succeeded(key, ip);
        return tokens(user.get().view(), UUID.randomUUID());
    }

    // noRollbackFor: thu hồi cả phiên phải được ghi lại dù kết quả là 401.
    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse refresh(String refreshToken) {
        String hash = hash(refreshToken);
        var user = lockOwner(hash).filter(UserAccounts.UserRow::active).orElseThrow(AuthService::invalidRefresh);
        // Đọc sau khi có khóa: lượt làm mới hoặc đăng xuất chạy trước có thể vừa đổi token này.
        RefreshRow token = jdbc.sql("select id, family_id, expires_at, revoked_at, rotated_at from refresh_token where token_hash = ?")
                .param(hash)
                .query((rs, i) -> new RefreshRow(rs.getObject("id", UUID.class), rs.getObject("family_id", UUID.class),
                        Sql.instant(rs, "expires_at"), Sql.instant(rs, "revoked_at"), Sql.instant(rs, "rotated_at")))
                .optional().orElseThrow(AuthService::invalidRefresh);
        Instant now = clock.instant();
        if (!token.expiresAt().isAfter(now)) {
            throw invalidRefresh();
        }
        if (token.revokedAt() == null) {
            jdbc.sql("update refresh_token set revoked_at = ?, rotated_at = ? where id = ?")
                    .params(Sql.ts(now), Sql.ts(now), token.id()).update();
        } else if (token.rotatedAt() == null) {
            throw invalidRefresh();
        } else if (now.isAfter(token.rotatedAt().plus(REFRESH_GRACE))) {
            int revoked = revokeFamily(token.familyId(), now);
            log.warn("Refresh token đã xoay bị dùng lại muộn, thu hồi cả phiên: user {}, family {}, {} token còn sống",
                    user.id(), token.familyId(), revoked);
            throw invalidRefresh();
        } else if (!familyAlive(token.familyId(), now)) {
            throw invalidRefresh();
        }
        return tokens(user.view(), token.familyId());
    }

    @Transactional
    public void logout(String refreshToken) {
        String hash = hash(refreshToken);
        if (lockOwner(hash).isEmpty()) {
            return;
        }
        UUID family = jdbc.sql("select family_id from refresh_token where token_hash = ?").param(hash).query(UUID.class).single();
        revokeFamily(family, clock.instant());
    }

    @Transactional
    public void revokeAllOf(UUID userId) {
        users.lock(userId);
        jdbc.sql("update refresh_token set revoked_at = ? where user_id = ? and revoked_at is null")
                .params(Sql.ts(clock.instant()), userId).update();
    }

    private Optional<UserAccounts.UserRow> lockOwner(String tokenHash) {
        return jdbc.sql("select user_id from refresh_token where token_hash = ?").param(tokenHash).query(UUID.class).optional()
                .flatMap(users::lock);
    }

    private int revokeFamily(UUID familyId, Instant now) {
        return jdbc.sql("update refresh_token set revoked_at = ? where family_id = ? and revoked_at is null")
                .params(Sql.ts(now), familyId).update();
    }

    private boolean familyAlive(UUID familyId, Instant now) {
        return jdbc.sql("select exists (select 1 from refresh_token where family_id = ? and revoked_at is null and expires_at > ?)")
                .params(familyId, Sql.ts(now)).query(Boolean.class).single();
    }

    private TokenResponse tokens(UserView user, UUID familyId) {
        String refresh = Hashes.randomToken();
        jdbc.sql("insert into refresh_token (id, user_id, token_hash, expires_at, family_id) values (?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), user.id(), hash(refresh), Sql.ts(clock.instant().plus(REFRESH_TTL)), familyId)
                .update();
        return new TokenResponse(issuer.issue(user), refresh, JwtIssuer.ACCESS_TTL.toSeconds(), user);
    }

    private static ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_INVALID", "Phiên đăng nhập đã hết hạn");
    }

    private static String hash(String refreshToken) {
        return Hashes.sha256Hex(refreshToken == null ? "" : refreshToken);
    }
}
