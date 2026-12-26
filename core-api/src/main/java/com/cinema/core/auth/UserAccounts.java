package com.cinema.core.auth;

import com.cinema.common.db.Sql;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Truy cập bảng user_account (không có RLS: đăng nhập xảy ra trước khi biết rạp). */
@Repository
public class UserAccounts {

    /** Liệt kê cột: với select *, thêm cột làm bản đang chạy lỗi một lúc khi cập nhật cuốn chiếu. */
    public static final String COLUMNS = "id, tenant_id, email, name, password_hash, roles, cinema_ids, active, "
            + "must_change_password, temp_password_expires_at, last_seen_at";

    public record UserRow(UUID id, UUID tenantId, String email, String name, String passwordHash,
                          List<String> roles, List<UUID> cinemaIds, boolean active,
                          boolean mustChangePassword, Instant tempPasswordExpiresAt, Instant lastSeenAt) {

        public UserView view() {
            return new UserView(id, email, name, mustChangePassword ? List.of() : roles, tenantId, cinemaIds, mustChangePassword);
        }
    }

    private final JdbcClient jdbc;

    public UserAccounts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRow> byEmail(String email) {
        return jdbc.sql("select " + COLUMNS + " from user_account where email = ?").param(email.trim().toLowerCase())
                .query(UserAccounts::map).optional();
    }

    public Optional<UserRow> byId(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from user_account where id = ?").param(id).query(UserAccounts::map).optional();
    }

    /** Khóa dòng tài khoản. Đường nào đổi refresh_token cũng phải khóa ở đây trước, để cùng thứ tự và không deadlock. */
    public Optional<UserRow> lock(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from user_account where id = ? for no key update").param(id)
                .query(UserAccounts::map).optional();
    }

    public boolean emailExists(String email) {
        return jdbc.sql("select count(*) from user_account where email = ?").param(email.trim().toLowerCase())
                .query(Long.class).single() > 0;
    }

    public void insert(UUID id, UUID tenantId, String email, String name, String passwordHash, List<String> roles, List<UUID> cinemaIds) {
        jdbc.sql("""
                insert into user_account (id, tenant_id, email, name, password_hash, roles, cinema_ids)
                values (?, ?, ?, ?, ?, ?, ?)""")
                .params(id, tenantId, email.trim().toLowerCase(), name, passwordHash,
                        roles.toArray(String[]::new), cinemaIds.toArray(UUID[]::new))
                .update();
    }

    /** Có {@code tempPasswordExpiresAt} thì mật khẩu là tạm. Trả false nếu email đã có người dùng, kể cả khi người khác vừa ghi xong. */
    public boolean insertStaff(UUID id, UUID tenantId, String email, String name, String passwordHash, List<String> roles,
                               List<UUID> cinemaIds, Instant tempPasswordExpiresAt) {
        return jdbc.sql("""
                insert into user_account (id, tenant_id, email, name, password_hash, roles, cinema_ids,
                                          must_change_password, temp_password_expires_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict (email) do nothing""")
                .params(id, tenantId, email.trim().toLowerCase(), name, passwordHash, roles.toArray(String[]::new),
                        cinemaIds.toArray(UUID[]::new), tempPasswordExpiresAt != null, Sql.ts(tempPasswordExpiresAt))
                .update() > 0;
    }

    /** Mật khẩu tạm: đăng nhập được tới {@code expiresAt} và phải đổi mới dùng tiếp. */
    public void setTempPassword(UUID id, String passwordHash, Instant expiresAt) {
        jdbc.sql("update user_account set password_hash = ?, must_change_password = true, temp_password_expires_at = ? where id = ?")
                .params(passwordHash, Sql.ts(expiresAt), id).update();
    }

    /** Mật khẩu do chính người dùng đặt: hết là mật khẩu tạm. */
    void setPassword(UUID id, String passwordHash) {
        jdbc.sql("""
                update user_account set password_hash = ?, must_change_password = false, temp_password_expires_at = null
                where id = ?""")
                .params(passwordHash, id).update();
    }

    void seen(UUID id, Instant at) {
        jdbc.sql("update user_account set last_seen_at = ? where id = ?").params(Sql.ts(at), id).update();
    }

    public static UserRow map(ResultSet rs, int i) throws SQLException {
        return new UserRow(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class), rs.getString("email"),
                rs.getString("name"), rs.getString("password_hash"), strings(rs.getArray("roles")),
                uuids(rs.getArray("cinema_ids")), rs.getBoolean("active"), rs.getBoolean("must_change_password"),
                Sql.instant(rs, "temp_password_expires_at"), Sql.instant(rs, "last_seen_at"));
    }

    static List<String> strings(Array a) throws SQLException {
        return a == null ? List.of() : Arrays.asList((String[]) a.getArray());
    }

    static List<UUID> uuids(Array a) throws SQLException {
        return a == null ? List.of() : Arrays.asList((UUID[]) a.getArray());
    }
}
