package com.cinema.core.auth;

import com.cinema.common.crypto.Hashes;
import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    public static final Duration REFRESH_TTL = Duration.ofDays(7);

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
        return tokens(user.get().view());
    }

    @Transactional
    public TokenResponse refresh(String refreshToken) {
        Instant now = clock.instant();
        UUID userId = jdbc.sql("""
                        select user_id from refresh_token
                        where token_hash = ? and revoked_at is null and expires_at > ? for update""")
                .params(Hashes.sha256Hex(nullToEmpty(refreshToken)), Sql.ts(now))
                .query(UUID.class).optional()
                .orElseThrow(AuthService::invalidRefresh);
        var user = users.byId(userId).filter(UserAccounts.UserRow::active).orElseThrow(AuthService::invalidRefresh);
        revoke(refreshToken);
        return tokens(user.view());
    }

    @Transactional
    public void logout(String refreshToken) {
        revoke(refreshToken);
    }

    @Transactional
    public void revokeAllOf(UUID userId) {
        jdbc.sql("update refresh_token set revoked_at = ? where user_id = ? and revoked_at is null")
                .params(Sql.ts(clock.instant()), userId).update();
    }

    private void revoke(String refreshToken) {
        jdbc.sql("update refresh_token set revoked_at = ? where token_hash = ? and revoked_at is null")
                .params(Sql.ts(clock.instant()), Hashes.sha256Hex(nullToEmpty(refreshToken))).update();
    }

    private TokenResponse tokens(UserView user) {
        String refresh = Hashes.randomToken();
        jdbc.sql("insert into refresh_token (id, user_id, token_hash, expires_at) values (?, ?, ?, ?)")
                .params(UUID.randomUUID(), user.id(), Hashes.sha256Hex(refresh), Sql.ts(clock.instant().plus(REFRESH_TTL)))
                .update();
        return new TokenResponse(issuer.issue(user), refresh, JwtIssuer.ACCESS_TTL.toSeconds(), user);
    }

    private static ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_INVALID", "Phiên đăng nhập đã hết hạn");
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
