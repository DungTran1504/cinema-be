package com.cinema.core.tenant;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Số cụm rạp của từng rạp, qua hàm cinema_counts() (bỏ qua RLS có kiểm soát). */
@Component
public class CinemaCounts {

    private final JdbcClient jdbc;

    public CinemaCounts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Map<UUID, Long> all() {
        Map<UUID, Long> result = new HashMap<>();
        jdbc.sql("select tenant_id, n from cinema_counts()").query(rs -> {
            result.put(rs.getObject("tenant_id", UUID.class), rs.getLong("n"));
        });
        return result;
    }
}
