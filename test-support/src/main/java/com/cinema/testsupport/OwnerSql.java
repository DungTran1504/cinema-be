package com.cinema.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Chạy SQL bằng role cinema_owner (không bị RLS) để dựng/kiểm dữ liệu trong test. */
public final class OwnerSql {

    private OwnerSql() {
    }

    public static int update(String sql, Object... params) {
        try (Connection c = connect(); var ps = c.prepareStatement(sql)) {
            bind(ps, params);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public static long count(String sql, Object... params) {
        Object v = single(sql, params);
        return v == null ? 0 : ((Number) v).longValue();
    }

    public static String string(String sql, Object... params) {
        Object v = single(sql, params);
        return v == null ? null : v.toString();
    }

    public static Object single(String sql, Object... params) {
        try (Connection c = connect(); var ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getObject(1) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void bind(java.sql.PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object p = params[i];
            if (p instanceof java.time.Instant t) {
                p = t.atOffset(java.time.ZoneOffset.UTC);
            }
            ps.setObject(i + 1, p);
        }
    }

    private static Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(CinemaContainers.jdbcUrl(), "cinema_owner", "owner");
        try (var s = c.createStatement()) {
            s.execute("set search_path = booking, core, paymock, public");
        }
        return c;
    }
}
