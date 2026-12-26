package com.cinema.core.auth;

import com.cinema.common.crypto.Hashes;
import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    public static final Duration REFRESH_TTL = Duration.ofDays(7);
    /** Token vừa xoay còn dùng lại được: F5 liên tiếp hay hai tab cùng làm mới không mất phiên. */
    public static final Duration REFRESH_GRACE = Duration.ofSeconds(20);

    static final int MIN_PASSWORD_LENGTH = 8;
    /** Giới hạn của bcrypt. */
    static final int MAX_PASSWORD_BYTES = 72;

    private record RefreshRow(UUID id, UUID familyId, Instant expiresAt, Instant revokedAt, Instant rotatedAt) {
    }

    private final UserAccounts users;
    private final JdbcClient jdbc;
    private final JwtIssuer issuer;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final LoginThrottle throttle;
    private final TransactionTemplate tx;
    private final String unknownUserHash;

    public AuthService(UserAccounts users, JdbcClient jdbc, JwtIssuer issuer, PasswordEncoder passwords, Clock clock,
                       LoginThrottle throttle, PlatformTransactionManager txManager) {
        this.users = users;
        this.jdbc = jdbc;
        this.issuer = issuer;
        this.passwords = passwords;
        this.clock = clock;
        this.throttle = throttle;
        this.tx = new TransactionTemplate(txManager);
        this.unknownUserHash = passwords.encode(Hashes.randomToken());
    }

    // Không @Transactional: bcrypt chậm, phải xong trước khi khóa dòng tài khoản và giữ kết nối.
    public TokenResponse login(String email, String password, String ip) {
        String key = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        throttle.check(key, ip);
        var found = users.byEmail(email == null ? "" : email);
        // Email lạ cũng tốn một lần bcrypt: thời gian trả lời không lộ tài khoản nào có thật.
        boolean correct = matches(password, found.map(UserAccounts.UserRow::passwordHash).orElse(unknownUserHash));
        TokenResponse session = correct && found.isPresent() ? tx.execute(s -> openSession(found.get(), key, ip)) : null;
        if (session == null) {
            throttle.failed(key, ip);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng");
        }
        return session;
    }

    /** Khóa rồi đọc lại: từ lúc kiểm mật khẩu, tài khoản có thể vừa bị khóa hoặc đổi mật khẩu; khi đó trả null. */
    private TokenResponse openSession(UserAccounts.UserRow checked, String key, String ip) {
        var user = users.lock(checked.id()).filter(UserAccounts.UserRow::active)
                .filter(u -> u.passwordHash().equals(checked.passwordHash())).orElse(null);
        if (user == null) {
            return null;
        }
        Instant now = clock.instant();
        if (user.tempPasswordExpiresAt() != null && !user.tempPasswordExpiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "TEMP_PASSWORD_EXPIRED",
                    "Mật khẩu tạm đã hết hạn. Bạn nhờ chủ rạp cấp lại nhé.");
        }
        throttle.succeeded(key, ip);
        users.seen(user.id(), now);
        return tokens(user.view(), UUID.randomUUID());
    }

    /** Đổi mật khẩu, đóng mọi phiên cũ và mở phiên mới. Như login: bcrypt làm trước, trong khóa chỉ đọc lại rồi ghi. */
    public TokenResponse changePassword(UUID userId, String current, String next, String ip) {
        if (next == null || next.length() < MIN_PASSWORD_LENGTH) {
            throw invalidNewPassword("tối thiểu " + MIN_PASSWORD_LENGTH + " ký tự");
        }
        if (next.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw invalidNewPassword("quá dài, tối đa " + MAX_PASSWORD_BYTES + " byte");
        }
        var checked = users.byId(userId).filter(UserAccounts.UserRow::active).orElseThrow(AuthService::sessionOver);
        throttle.check(checked.email(), ip);
        TokenResponse session = null;
        if (matches(current, checked.passwordHash())) {
            if (next.equals(current)) {
                throw invalidNewPassword("phải khác mật khẩu hiện tại");
            }
            String nextHash = passwords.encode(next);
            session = tx.execute(s -> replacePassword(checked, nextHash, ip));
        }
        if (session == null) {
            throttle.failed(checked.email(), ip);
            throw new ApiException(HttpStatus.BAD_REQUEST, "WRONG_PASSWORD", "Mật khẩu hiện tại không đúng");
        }
        return session;
    }

    /** Trả null nếu mật khẩu đã bị đổi từ lúc kiểm. */
    private TokenResponse replacePassword(UserAccounts.UserRow checked, String nextHash, String ip) {
        var user = users.lock(checked.id()).filter(UserAccounts.UserRow::active).orElseThrow(AuthService::sessionOver);
        if (!user.passwordHash().equals(checked.passwordHash())) {
            return null;
        }
        users.setPassword(user.id(), nextHash);
        revokeAllOf(user.id());
        throttle.succeeded(user.email(), ip);
        return tokens(users.byId(user.id()).orElseThrow().view(), UUID.randomUUID());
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
        users.seen(user.id(), now);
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

    private boolean matches(String password, String hash) {
        return password != null && passwords.matches(password, hash);
    }

    private static ApiException invalidNewPassword(String reason) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mật khẩu mới chưa hợp lệ",
                Map.of("fields", Map.of("newPassword", reason)));
    }

    private static ApiException sessionOver() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Phiên đăng nhập đã hết hạn");
    }

    private static ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_INVALID", "Phiên đăng nhập đã hết hạn");
    }

    private static String hash(String refreshToken) {
        return Hashes.sha256Hex(refreshToken == null ? "" : refreshToken);
    }
}
