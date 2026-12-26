package com.cinema.booking.seatmap;

import com.cinema.booking.config.RedisGuard;
import com.cinema.booking.inventory.HeldBy;
import com.cinema.booking.inventory.SeatStatus;
import com.cinema.common.db.Sql;
import com.cinema.common.domain.SeatType;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Ảnh chụp sơ đồ ghế (đã đổi trạng thái sang dạng công khai), cache Redis 5 giây. */
@Component
public class SeatMapQuery {

    static final Duration CACHE_TTL = Duration.ofSeconds(5);

    // Không ghi ảnh chụp cũ hơn version đã phát (đọc DB trước commit, ghi cache sau khi publisher đã xóa).
    private static final RedisScript<Long> CACHE_IF_FRESH = RedisScript.of("""
            local v = redis.call('GET', KEYS[2])
            if v and tonumber(v) > tonumber(ARGV[2]) then return 0 end
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[3])
            return 1""", Long.class);

    record Cached(UUID tenantId, SeatMapSnapshot snapshot) {
    }

    private final JdbcClient jdbc;
    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate readTx;
    private final RedisGuard guard;

    public SeatMapQuery(JdbcClient jdbc, StringRedisTemplate redis, JsonMapper json, Clock clock, PlatformTransactionManager tx,
                        RedisGuard guard) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.json = json;
        this.clock = clock;
        this.guard = guard;
        this.readTx = new TransactionTemplate(tx);
        this.readTx.setReadOnly(true);
    }

    public static String cacheKey(UUID showtimeId) {
        return "seatmap:" + showtimeId;
    }

    /** Version mới nhất đã phát của suất. */
    public static String versionKey(UUID showtimeId) {
        return "seatmap-ver:" + showtimeId;
    }

    public SeatMapSnapshot snapshot(UUID showtimeId) {
        UUID tenant = TenantContext.require();
        String cached = guard.call(() -> redis.opsForValue().get(cacheKey(showtimeId)), null);
        if (cached != null) {
            Cached c = json.readValue(cached, Cached.class);
            if (!c.tenantId().equals(tenant)) {
                throw notFound();
            }
            return c.snapshot();
        }
        SeatMapSnapshot s = readTx.execute(st -> load(showtimeId));
        guard.call(() -> redis.execute(CACHE_IF_FRESH, List.of(cacheKey(showtimeId), versionKey(showtimeId)),
                json.writeValueAsString(new Cached(tenant, s)), String.valueOf(s.version()), String.valueOf(CACHE_TTL.toMillis())), null);
        return s;
    }

    public List<Availability> availability(List<UUID> showtimeIds) {
        TenantContext.require();
        Instant now = clock.instant();
        return readTx.execute(st -> jdbc.sql("""
                        select showtime_id,
                               count(*) filter (where status = 'AVAILABLE' or (status = 'HELD' and hold_expires_at < ?)) as available,
                               count(*) filter (where status <> 'BLOCKED') as total,
                               count(*) filter (where status = 'SOLD') as sold,
                               count(*) filter (where status = 'PENDING_PAYMENT' or (status = 'HELD' and hold_expires_at >= ?)) as held
                        from seat_inventory where showtime_id = any(?) group by showtime_id""")
                .params(Sql.ts(now), Sql.ts(now), showtimeIds.toArray(UUID[]::new))
                .query((rs, i) -> new Availability(rs.getObject("showtime_id", UUID.class), rs.getLong("available"), rs.getLong("total"),
                        rs.getLong("sold"), rs.getLong("held")))
                .list());
    }

    public UUID cinemaOf(UUID showtimeId) {
        TenantContext.require();
        return readTx.execute(st -> jdbc.sql("select cinema_id from showtime_state where showtime_id = ?").param(showtimeId)
                .query(UUID.class).optional().orElseThrow(SeatMapQuery::notFound));
    }

    private SeatMapSnapshot load(UUID showtimeId) {
        Instant now = clock.instant();
        record Head(long version, String salesStatus, Instant salesCloseAt, Instant startsAt, String movie, String cinema, String room,
                    int rows, int cols, List<String> labels) {
        }
        // Liệt kê cột: với select *, thêm cột làm bản đang chạy lỗi một lúc khi cập nhật cuốn chiếu.
        Head h = jdbc.sql("""
                        select version, sales_status, sales_close_at, starts_at, movie_title, cinema_name, room_name, rows, cols, row_labels
                        from showtime_state where showtime_id = ?""").param(showtimeId)
                .query((rs, i) -> new Head(rs.getLong("version"), rs.getString("sales_status"), Sql.instant(rs, "sales_close_at"),
                        Sql.instant(rs, "starts_at"), rs.getString("movie_title"), rs.getString("cinema_name"), rs.getString("room_name"),
                        rs.getInt("rows"), rs.getInt("cols"), Arrays.asList((String[]) rs.getArray("row_labels").getArray())))
                .optional().orElseThrow(SeatMapQuery::notFound);
        List<SeatState> seats = jdbc.sql("select * from seat_inventory where showtime_id = ? order by row_idx, col_idx, seat_label")
                .param(showtimeId)
                .query((rs, i) -> {
                    SeatStatus status = SeatStatus.valueOf(rs.getString("status"));
                    String heldBy = rs.getString("held_by");
                    Instant expires = Sql.instant(rs, "hold_expires_at");
                    if (status == SeatStatus.PENDING_PAYMENT) {
                        status = SeatStatus.HELD;
                    } else if (status == SeatStatus.HELD && expires != null && expires.isBefore(now)) {
                        status = SeatStatus.AVAILABLE;
                        heldBy = null;
                    }
                    return new SeatState(rs.getObject("seat_id", UUID.class), rs.getString("seat_label"),
                            SeatType.valueOf(rs.getString("seat_type")), rs.getLong("price"), status,
                            status == SeatStatus.HELD && heldBy != null ? HeldBy.valueOf(heldBy) : null,
                            rs.getInt("row_idx"), rs.getInt("col_idx"), rs.getInt("col_span"));
                })
                .list();
        String sales = h.salesStatus().equals("ON_SALE") && !now.isBefore(h.salesCloseAt()) ? "CLOSED" : h.salesStatus();
        return new SeatMapSnapshot(showtimeId, h.version(), sales, h.salesCloseAt(), h.startsAt(), h.movie(), h.cinema(), h.room(), h.rows(),
                h.cols(), h.labels(), seats);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất chiếu");
    }
}
