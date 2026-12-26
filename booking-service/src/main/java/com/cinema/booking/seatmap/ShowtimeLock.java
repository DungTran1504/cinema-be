package com.cinema.booking.seatmap;

import com.cinema.common.db.Sql;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Khóa dòng showtime_state. Mọi thay đổi ghế của một suất khóa ở đây trước, nên thứ tự khóa luôn là
 * suất → lượt giữ → ghế (không deadlock); version chỉ tăng qua {@link #next} khi ghế thật sự đổi.
 */
@Component
public class ShowtimeLock {

    public record Locked(UUID cinemaId, long version, String salesStatus, Instant salesCloseAt, boolean onlineSales) {
    }

    private final JdbcClient jdbc;

    public ShowtimeLock(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Locked> lock(UUID showtimeId) {
        return jdbc.sql("""
                        select cinema_id, version, sales_status, sales_close_at, online_sales from showtime_state
                        where showtime_id = ? for update""")
                .param(showtimeId)
                .query((rs, i) -> new Locked(rs.getObject("cinema_id", UUID.class), rs.getLong("version"), rs.getString("sales_status"),
                        Sql.instant(rs, "sales_close_at"), rs.getBoolean("online_sales")))
                .optional();
    }

    /** Tăng version trong giao dịch đang giữ khóa suất. */
    public long next(UUID showtimeId) {
        return jdbc.sql("update showtime_state set version = version + 1 where showtime_id = ? returning version")
                .param(showtimeId).query(Long.class).single();
    }
}
