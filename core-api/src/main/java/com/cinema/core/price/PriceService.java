package com.cinema.core.price;

import com.cinema.common.db.Sql;
import com.cinema.common.domain.SeatType;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.cinema.CinemaService;
import com.cinema.core.security.Access;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PriceService {

    private static final long MAX_PRICE = 10_000_000;
    private static final int MAX_DIFFERENT = 20;

    // Tham số giá theo thứ tự NORMAL, VIP, COUPLE; loại chưa đặt giá là 0. Chỉ nối tên phim, phòng cho các suất trả về.
    private static final String DIFFERENT = """
            with sellable as materialized (
                select room_id, bool_or(seat_type = 'NORMAL') as has_normal, bool_or(seat_type = 'VIP') as has_vip,
                       bool_or(seat_type = 'COUPLE') as has_couple
                from seat where not broken and room_id in (select id from room where cinema_id = ?) group by room_id
            ), nearest as (
                select s.*, t.has_normal, t.has_vip, t.has_couple, count(*) over () as total
                from showtime s join sellable t on t.room_id = s.room_id
                where s.cinema_id = ? and s.starts_at > ? and s.status <> 'CANCELLED'
                  and (t.has_normal and s.price_normal <> ? or t.has_vip and s.price_vip <> ? or t.has_couple and s.price_couple <> ?)
                order by s.starts_at, s.id limit ?
            )
            select n.id, m.title, r.name as room_name, n.starts_at, n.format, n.status, n.price_normal, n.price_vip, n.price_couple,
                   n.has_normal, n.has_vip, n.has_couple, n.total
            from nearest n join room r on r.id = n.room_id join movie m on m.id = n.movie_id
            order by n.starts_at, n.id""";

    private final JdbcClient jdbc;
    private final CinemaService cinemas;
    private final Clock clock;

    public PriceService(JdbcClient jdbc, CinemaService cinemas, Clock clock) {
        this.jdbc = jdbc;
        this.cinemas = cinemas;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Map<String, Long> get(UUID cinemaId) {
        CinemaPrincipal p = Access.requireAny(Access.STAFF);
        cinemas.requireCinemaVisible(cinemaId);
        Access.requireCinema(p, cinemaId);
        return prices(cinemaId);
    }

    /** Giá theo loại ghế (loại chưa đặt = 0). Gọi trong giao dịch có tenant. */
    public Map<String, Long> prices(UUID cinemaId) {
        Map<String, Long> result = unpriced();
        jdbc.sql("select seat_type, amount from price where cinema_id = ?").param(cinemaId)
                .query(rs -> {
                    result.put(rs.getString("seat_type"), rs.getLong("amount"));
                });
        return result;
    }

    /** Bảng giá kèm người sửa gần nhất và các suất sắp chiếu có giá khác. */
    @Transactional(readOnly = true)
    public PriceBoard board(UUID cinemaId) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        cinemas.requireCinemaVisible(cinemaId);
        Access.requireCinema(p, cinemaId);
        record Row(String type, long amount, Instant updatedAt, String updatedBy) {
        }
        // user_account không có RLS nên phải tự lọc theo rạp.
        List<Row> rows = jdbc.sql("""
                select p.seat_type, p.amount, p.updated_at, u.name from price p
                left join user_account u on u.id = p.updated_by and u.tenant_id = p.tenant_id where p.cinema_id = ?""")
                .param(cinemaId)
                .query((rs, i) -> new Row(rs.getString("seat_type"), rs.getLong("amount"), Sql.instant(rs, "updated_at"),
                        rs.getString("name")))
                .list();
        Map<String, Long> prices = unpriced();
        rows.forEach(r -> prices.put(r.type(), r.amount()));
        Optional<Row> last = rows.stream().filter(r -> r.updatedAt() != null).max(Comparator.comparing(Row::updatedAt));
        AtomicLong total = new AtomicLong();
        List<PriceBoard.DifferentShow> different = jdbc.sql(DIFFERENT)
                .params(cinemaId, cinemaId, Sql.ts(clock.instant()), prices.get("NORMAL"), prices.get("VIP"), prices.get("COUPLE"),
                        MAX_DIFFERENT)
                .query((rs, i) -> {
                    total.set(rs.getLong("total"));
                    return different(rs);
                })
                .list();
        return new PriceBoard(prices, last.map(Row::updatedAt).orElse(null), last.map(Row::updatedBy).orElse(null), different, total.get());
    }

    private static PriceBoard.DifferentShow different(ResultSet rs) throws SQLException {
        Map<String, Long> prices = new LinkedHashMap<>();
        for (SeatType t : SeatType.values()) {
            String type = t.name().toLowerCase(Locale.ROOT);
            if (rs.getBoolean("has_" + type)) {
                prices.put(t.name(), rs.getLong("price_" + type));
            }
        }
        return new PriceBoard.DifferentShow(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("room_name"),
                Sql.instant(rs, "starts_at"), rs.getString("format"), rs.getString("status"), prices);
    }

    @Transactional
    public Map<String, Long> put(UUID cinemaId, Map<String, Long> prices) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        cinemas.requireCinemaVisible(cinemaId);
        Access.requireCinema(p, cinemaId);
        validate(prices);
        // Hai người cùng lưu thì lần lượt: người sau so với giá người trước vừa ghi.
        jdbc.sql("select id from cinema where id = ? for no key update").param(cinemaId).query(UUID.class).single();
        Map<String, Long> current = prices(cinemaId);
        Instant now = clock.instant();
        prices.forEach((type, amount) -> {
            if (amount.equals(current.get(type))) {
                return;
            }
            jdbc.sql("""
                    insert into price (tenant_id, cinema_id, seat_type, amount, updated_at, updated_by) values (?, ?, ?, ?, ?, ?)
                    on conflict (cinema_id, seat_type) do update set amount = excluded.amount, updated_at = excluded.updated_at,
                                                                     updated_by = excluded.updated_by""")
                    .params(TenantContext.require(), cinemaId, type, amount, Sql.ts(now), p.userId()).update();
        });
        return prices(cinemaId);
    }

    private static Map<String, Long> unpriced() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (SeatType t : SeatType.values()) {
            result.put(t.name(), 0L);
        }
        return result;
    }

    private static void validate(Map<String, Long> prices) {
        Map<String, Object> fields = new LinkedHashMap<>();
        prices.forEach((type, amount) -> {
            if (amount == null || amount < 0 || Arrays.stream(SeatType.values()).noneMatch(t -> t.name().equals(type))) {
                fields.put(type, "không hợp lệ");
            } else if (amount > MAX_PRICE) {
                fields.put(type, "tối đa 10.000.000 ₫");
            }
        });
        if (!fields.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Giá không hợp lệ", Map.of("fields", fields));
        }
    }
}
