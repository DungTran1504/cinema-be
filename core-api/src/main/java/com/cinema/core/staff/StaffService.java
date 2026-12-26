package com.cinema.core.staff;

import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.auth.AuthService;
import com.cinema.core.auth.UserAccounts;
import com.cinema.core.security.Access;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffService {

    public record PatchStaffRequest(List<String> roles, List<UUID> cinemaIds, Boolean active) {
    }

    private static final Set<String> GRANTABLE = Set.of(Role.CINEMA_MANAGER.name(), Role.CASHIER.name(), Role.TICKET_CHECKER.name());

    private final JdbcClient jdbc;
    private final UserAccounts users;
    private final PasswordEncoder passwords;
    private final AuthService auth;

    public StaffService(JdbcClient jdbc, UserAccounts users, PasswordEncoder passwords, AuthService auth) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwords = passwords;
        this.auth = auth;
    }

    @Transactional(readOnly = true)
    public List<StaffView> list() {
        Access.requireAny(Role.TENANT_OWNER);
        return jdbc.sql("select " + UserAccounts.COLUMNS + " from user_account where tenant_id = ? order by created_at")
                .param(TenantContext.require())
                .query((rs, i) -> view(UserAccountsRow.of(rs))).list();
    }

    @Transactional
    public StaffView create(CreateStaffRequest r) {
        Access.requireAny(Role.TENANT_OWNER);
        Map<String, Object> fields = new LinkedHashMap<>();
        if (r.email() == null || !r.email().contains("@")) {
            fields.put("email", "không hợp lệ");
        } else if (users.emailExists(r.email())) {
            fields.put("email", "đã tồn tại");
        }
        if (r.name() == null || r.name().isBlank()) {
            fields.put("name", "bắt buộc");
        }
        if (r.password() == null || r.password().length() < 8) {
            fields.put("password", "tối thiểu 8 ký tự");
        }
        checkRolesAndCinemas(r.roles(), r.cinemaIds(), fields);
        failIf(fields);
        UUID id = UUID.randomUUID();
        users.insert(id, TenantContext.require(), r.email(), r.name(), passwords.encode(r.password()), r.roles(),
                r.cinemaIds() == null ? List.of() : r.cinemaIds());
        return get(id);
    }

    @Transactional
    public StaffView patch(UUID id, PatchStaffRequest r) {
        Access.requireAny(Role.TENANT_OWNER);
        StaffView current = get(id);
        if (current.roles().contains(Role.TENANT_OWNER.name())) {
            throw Access.forbidden();
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        List<String> roles = r.roles() == null ? current.roles() : r.roles();
        List<UUID> cinemas = r.cinemaIds() == null ? current.cinemaIds() : r.cinemaIds();
        checkRolesAndCinemas(roles, cinemas, fields);
        failIf(fields);
        jdbc.sql("update user_account set roles = ?, cinema_ids = ? where id = ?")
                .params(roles.toArray(String[]::new), cinemas.toArray(UUID[]::new), id).update();
        if (r.active() != null) {
            jdbc.sql("update user_account set active = ? where id = ?").params(r.active(), id).update();
            if (!r.active()) {
                auth.revokeAllOf(id);
            }
        }
        return get(id);
    }

    private StaffView get(UUID id) {
        return jdbc.sql("select " + UserAccounts.COLUMNS + " from user_account where id = ? and tenant_id = ?")
                .params(id, TenantContext.require())
                .query((rs, i) -> view(UserAccountsRow.of(rs))).optional().orElseThrow(Access::notFound);
    }

    private void checkRolesAndCinemas(List<String> roles, List<UUID> cinemaIds, Map<String, Object> fields) {
        if (roles == null || roles.isEmpty() || !GRANTABLE.containsAll(roles)) {
            fields.put("roles", "chỉ gồm CINEMA_MANAGER, CASHIER, TICKET_CHECKER");
        }
        if (cinemaIds != null && !cinemaIds.isEmpty()) {
            long found = jdbc.sql("select count(*) from cinema where id = any(?)").param(cinemaIds.toArray(UUID[]::new))
                    .query(Long.class).single();
            if (found != cinemaIds.size()) {
                fields.put("cinemaIds", "có cụm rạp không thuộc rạp này");
            }
        }
    }

    private static void failIf(Map<String, Object> fields) {
        if (!fields.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thông tin nhân viên chưa hợp lệ", Map.of("fields", fields));
        }
    }

    private static StaffView view(UserAccounts.UserRow u) {
        return new StaffView(u.id(), u.email(), u.name(), u.roles(), u.cinemaIds(), u.active());
    }
}
