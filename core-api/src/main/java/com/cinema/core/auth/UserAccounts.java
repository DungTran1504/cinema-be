package com.cinema.core.auth;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Truy cập bảng user_account (không có RLS: đăng nhập xảy ra trước khi biết rạp). */
@Repository
public class UserAccounts {

    public record UserRow(UUID id, UUID tenantId, String email, String name, String passwordHash,
                          List<String> roles, List<UUID> cinemaIds, boolean active) {

        public UserView view() {
            return new UserView(id, email, name, roles, tenantId, cinemaIds);
        }
    }

    private final JdbcClient jdbc;

    public UserAccounts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRow> byEmail(String email) {
        return jdbc.sql("select * from user_account where email = ?").param(email.trim().toLowerCase())
                .query(UserAccounts::map).optional();
    }

    /** Khóa dòng tài khoản. Đường nào đổi refresh_token cũng phải khóa ở đây trước, để cùng thứ tự và không deadlock. */
    public Optional<UserRow> lock(UUID id) {
        return jdbc.sql("select * from user_account where id = ? for no key update").param(id).query(UserAccounts::map).optional();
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

    public static UserRow map(ResultSet rs, int i) throws SQLException {
        return new UserRow(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class), rs.getString("email"),
                rs.getString("name"), rs.getString("password_hash"), strings(rs.getArray("roles")),
                uuids(rs.getArray("cinema_ids")), rs.getBoolean("active"));
    }

    static List<String> strings(Array a) throws SQLException {
        return a == null ? List.of() : Arrays.asList((String[]) a.getArray());
    }

    static List<UUID> uuids(Array a) throws SQLException {
        return a == null ? List.of() : Arrays.asList((UUID[]) a.getArray());
    }
}
