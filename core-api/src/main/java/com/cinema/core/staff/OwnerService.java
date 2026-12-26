package com.cinema.core.staff;

import com.cinema.common.security.Role;
import com.cinema.core.auth.UserAccounts;
import com.cinema.core.security.Access;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Chủ rạp của một rạp, do chủ nền tảng quản lý; quyền đã kiểm ở đường dẫn /platform. */
@Service
public class OwnerService {

    private final JdbcClient jdbc;
    private final UserAccounts users;
    private final StaffService staff;

    OwnerService(JdbcClient jdbc, UserAccounts users, StaffService staff) {
        this.jdbc = jdbc;
        this.users = users;
        this.staff = staff;
    }

    public List<StaffView> owners(UUID tenantId) {
        return jdbc.sql("select " + UserAccounts.COLUMNS + " from user_account where tenant_id = ? and ? = any(roles) order by created_at")
                .params(tenantId, Role.TENANT_OWNER.name())
                .query((rs, i) -> StaffView.of(UserAccountsRow.of(rs))).list();
    }

    public IssuedStaff reissue(UUID tenantId, UUID userId) {
        return staff.issueTempPassword(() -> users.lock(userId)
                .filter(u -> tenantId.equals(u.tenantId()) && u.roles().contains(Role.TENANT_OWNER.name()))
                .orElseThrow(Access::notFound));
    }
}
