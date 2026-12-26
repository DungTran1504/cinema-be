package com.cinema.core.staff;

import com.cinema.common.crypto.Hashes;
import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.auth.AuthService;
import com.cinema.core.auth.PasswordRules;
import com.cinema.core.auth.UserAccounts;
import com.cinema.core.security.Access;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StaffService {

    public record PatchStaffRequest(String name, List<String> roles, List<UUID> cinemaIds, Boolean active) {
    }

    private static final Set<String> GRANTABLE = Set.of(Role.CINEMA_MANAGER.name(), Role.CASHIER.name(), Role.TICKET_CHECKER.name());
    private static final int MAX_NAME_LENGTH = 80;
    /** Không nói email thuộc rạp nào. */
    private static final String EMAIL_TAKEN = "đã tồn tại";
    /** Bỏ 0 O 1 l I: người nhận phải gõ lại bằng tay. */
    private static final String TEMP_PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final int TEMP_PASSWORD_LENGTH = 10;
    private static final Duration TEMP_PASSWORD_TTL = Duration.ofHours(48);

    private final JdbcClient jdbc;
    private final UserAccounts users;
    private final PasswordEncoder passwords;
    private final AuthService auth;
    private final Clock clock;
    private final TransactionTemplate tx;

    public StaffService(JdbcClient jdbc, UserAccounts users, PasswordEncoder passwords, AuthService auth, Clock clock,
                        PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwords = passwords;
        this.auth = auth;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    @Transactional(readOnly = true)
    public List<StaffView> list() {
        Access.requireAny(Role.TENANT_OWNER);
        return jdbc.sql("select " + UserAccounts.COLUMNS + " from user_account where tenant_id = ? order by created_at")
                .param(TenantContext.require())
                .query((rs, i) -> view(UserAccountsRow.of(rs))).list();
    }

    // Không @Transactional: bcrypt chậm, phải nằm ngoài giao dịch (reissuePassword cũng vậy).
    public IssuedStaff create(CreateStaffRequest r) {
        Access.requireAny(Role.TENANT_OWNER);
        tx.executeWithoutResult(s -> checkNew(r));
        String tempPassword = r.password() == null ? newTempPassword() : null;
        String hash = passwords.encode(tempPassword == null ? r.password() : tempPassword);
        return tx.execute(s -> {
            UUID id = UUID.randomUUID();
            if (!users.insertStaff(id, TenantContext.require(), r.email(), r.name(), hash, r.roles(), r.cinemaIds(),
                    tempPassword == null ? null : tempPasswordExpiry())) {
                throw invalid(Map.of("email", EMAIL_TAKEN));
            }
            return new IssuedStaff(get(id), tempPassword);
        });
    }

    /** Mật khẩu cũ và mọi phiên của người này hết dùng ngay. */
    public IssuedStaff reissuePassword(UUID id) {
        Access.requireAny(Role.TENANT_OWNER);
        String tempPassword = newTempPassword();
        String hash = passwords.encode(tempPassword);
        return tx.execute(s -> {
            var user = lockStaff(id);
            if (!user.active()) {
                throw new ApiException(HttpStatus.CONFLICT, "STAFF_LOCKED", "Tài khoản đang khóa. Mở khóa trước rồi cấp mật khẩu nhé.");
            }
            users.setTempPassword(id, hash, tempPasswordExpiry());
            auth.revokeAllOf(id);
            auth.forgetFailures(user.email());
            return new IssuedStaff(get(id), tempPassword);
        });
    }

    @Transactional
    public StaffView patch(UUID id, PatchStaffRequest r) {
        Access.requireAny(Role.TENANT_OWNER);
        UserAccounts.UserRow current = lockStaff(id);
        Map<String, Object> fields = new LinkedHashMap<>();
        if (r.name() != null) {
            checkName(r.name(), fields);
        }
        List<String> roles = r.roles() == null ? current.roles() : r.roles();
        List<UUID> cinemas = r.cinemaIds() == null ? current.cinemaIds() : r.cinemaIds();
        checkRolesAndCinemas(roles, cinemas, fields);
        failIf(fields);
        jdbc.sql("update user_account set name = ?, roles = ?, cinema_ids = ?, active = ? where id = ?")
                .params(r.name() == null ? current.name() : r.name(), roles.toArray(String[]::new), cinemas.toArray(UUID[]::new),
                        r.active() == null ? current.active() : r.active(), id)
                .update();
        if (Boolean.FALSE.equals(r.active())) {
            auth.revokeAllOf(id);
        }
        return get(id);
    }

    /** Khóa rồi mới đọc: hai người cùng sửa thì người sau thấy bản vừa ghi. Tài khoản chủ rạp không sửa được ở đây. */
    private UserAccounts.UserRow lockStaff(UUID id) {
        UUID tenant = TenantContext.require();
        var user = users.lock(id).filter(u -> tenant.equals(u.tenantId())).orElseThrow(Access::notFound);
        if (user.roles().contains(Role.TENANT_OWNER.name())) {
            throw Access.forbidden();
        }
        return user;
    }

    private static String newTempPassword() {
        return Hashes.randomCode(TEMP_PASSWORD_ALPHABET, TEMP_PASSWORD_LENGTH);
    }

    private Instant tempPasswordExpiry() {
        return clock.instant().plus(TEMP_PASSWORD_TTL);
    }

    private StaffView get(UUID id) {
        return jdbc.sql("select " + UserAccounts.COLUMNS + " from user_account where id = ? and tenant_id = ?")
                .params(id, TenantContext.require())
                .query((rs, i) -> view(UserAccountsRow.of(rs))).optional().orElseThrow(Access::notFound);
    }

    private void checkNew(CreateStaffRequest r) {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (r.email() == null || !r.email().contains("@")) {
            fields.put("email", "không hợp lệ");
        } else if (users.emailExists(r.email())) {
            fields.put("email", EMAIL_TAKEN);
        }
        checkName(r.name(), fields);
        if (r.password() != null) {
            PasswordRules.problem(r.password()).ifPresent(reason -> fields.put("password", reason));
        }
        checkRolesAndCinemas(r.roles(), r.cinemaIds() == null ? List.of() : r.cinemaIds(), fields);
        if (r.cinemaIds() == null) {
            // Danh sách trống là mọi cụm, nên quên gửi thì không được hiểu thành trống.
            fields.put("cinemaIds", "bắt buộc");
        }
        failIf(fields);
    }

    private static void checkName(String name, Map<String, Object> fields) {
        if (name == null || name.isBlank()) {
            fields.put("name", "bắt buộc");
        } else if (name.length() > MAX_NAME_LENGTH) {
            fields.put("name", "tối đa " + MAX_NAME_LENGTH + " ký tự");
        }
    }

    private void checkRolesAndCinemas(List<String> roles, List<UUID> cinemaIds, Map<String, Object> fields) {
        if (roles == null || roles.isEmpty() || !GRANTABLE.containsAll(roles)) {
            fields.put("roles", "chỉ gồm CINEMA_MANAGER, CASHIER, TICKET_CHECKER");
        }
        if (!cinemaIds.isEmpty()) {
            long found = jdbc.sql("select count(*) from cinema where id = any(?)").param(cinemaIds.toArray(UUID[]::new))
                    .query(Long.class).single();
            if (found != cinemaIds.size()) {
                fields.put("cinemaIds", "có cụm rạp không thuộc rạp này");
            }
        }
    }

    private static void failIf(Map<String, Object> fields) {
        if (!fields.isEmpty()) {
            throw invalid(fields);
        }
    }

    private static ApiException invalid(Map<String, Object> fields) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thông tin nhân viên chưa hợp lệ", Map.of("fields", fields));
    }

    private static StaffView view(UserAccounts.UserRow u) {
        return new StaffView(u.id(), u.email(), u.name(), u.roles(), u.cinemaIds(), u.active(), u.mustChangePassword(),
                u.tempPasswordExpiresAt(), u.lastSeenAt());
    }
}
