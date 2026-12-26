package com.cinema.core.movie;

import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.time.CinemaTime;
import com.cinema.common.web.ApiException;
import com.cinema.core.security.Access;
import com.cinema.core.sync.BookingSync;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MovieService {

    private static final Logger log = LoggerFactory.getLogger(MovieService.class);

    private final JdbcClient jdbc;
    private final BookingSync bookingSync;
    private final Clock clock;

    public MovieService(JdbcClient jdbc, BookingSync bookingSync, Clock clock) {
        this.jdbc = jdbc;
        this.bookingSync = bookingSync;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MovieView> list(String status) {
        Access.requireAny(Access.STAFF);
        return query(status);
    }

    /** Số suất theo phim ở mọi cụm của rạp; tuần tính từ thứ Hai, giờ Việt Nam. */
    @Transactional(readOnly = true)
    public List<MovieStats> stats() {
        Access.requireAny(Access.MANAGERS);
        Instant now = clock.instant();
        LocalDate monday = CinemaTime.businessDate(now).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var from = Sql.ts(CinemaTime.startOfDay(monday));
        var to = Sql.ts(CinemaTime.startOfDay(monday.plusWeeks(1)));
        // Đọc lùi thêm một ngày: suất khuya Chủ Nhật còn bán 15 phút sau giờ chiếu, có thể lấn sang thứ Hai.
        return jdbc.sql("""
                select movie_id, count(*) filter (where starts_at >= ? and starts_at < ?) as week_shows,
                       count(*) filter (where starts_at > ?) as upcoming_shows,
                       count(*) filter (where status = 'ON_SALE' and sales_close_at > ?) as on_sale_shows
                from showtime where status <> 'CANCELLED' and starts_at >= ? group by movie_id""")
                .params(from, to, Sql.ts(now), Sql.ts(now), Sql.ts(CinemaTime.startOfDay(monday.minusDays(1))))
                .query((rs, i) -> new MovieStats(rs.getObject("movie_id", UUID.class), rs.getLong("week_shows"),
                        rs.getLong("upcoming_shows"), rs.getLong("on_sale_shows")))
                .list();
    }

    @Transactional(readOnly = true)
    public List<MovieView> listPublic(String status) {
        TenantContext.require();
        return query(status).stream().filter(m -> sellsOnline(m.status())).toList();
    }

    @Transactional(readOnly = true)
    public MovieView getPublic(UUID id) {
        TenantContext.require();
        return find(id).filter(m -> sellsOnline(m.status())).orElseThrow(Access::notFound);
    }

    @Transactional
    public MovieView create(MovieRequest r) {
        Access.requireAny(Access.MANAGERS);
        validate(r);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into movie (id, tenant_id, title, duration_minutes, age_rating, genres, language, description, director,
                                   cast_names, poster_url, release_date, status)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, TenantContext.require(), r.title(), r.durationMinutes(), r.ageRating(), genres(r), r.language(),
                        r.description(), r.director(), r.castNames(), r.posterUrl(), r.releaseDate(), status(r))
                .update();
        return find(id).orElseThrow();
    }

    @Transactional
    public MovieView update(UUID id, MovieRequest r) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        // Khóa cùng mức với câu update bên dưới, nên không chặn người đang xếp suất nháp cho phim.
        String before = jdbc.sql("select status from movie where id = ? for no key update").param(id).query(String.class).optional()
                .orElseThrow(Access::notFound);
        validate(r);
        int updated = jdbc.sql("""
                update movie set title = ?, duration_minutes = ?, age_rating = ?, genres = ?, language = ?, description = ?,
                                 director = ?, cast_names = ?, poster_url = ?, release_date = ?, status = ?,
                                 version = version + 1
                where id = ? and (cast(? as int) is null or version = ?)""")
                .params(r.title(), r.durationMinutes(), r.ageRating(), genres(r), r.language(), r.description(), r.director(),
                        r.castNames(), r.posterUrl(), r.releaseDate(), status(r), id, r.version(), r.version())
                .update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "MOVIE_CHANGED", "Phim này vừa được người khác sửa");
        }
        // Thiếu trạng thái là COMING_SOON, nên với phim đang ngừng chiếu cũng tính là chiếu lại.
        if (sellsOnline(before) != sellsOnline(status(r)) && !p.has(Role.TENANT_OWNER)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_ONLY", "Chỉ chủ rạp được cho phim ngừng chiếu hoặc chiếu lại");
        }
        syncOnlineSales(id, before, status(r));
        return find(id).orElseThrow();
    }

    /** Phim ngừng chiếu thì chỉ còn bán ở quầy. */
    public static boolean sellsOnline(String status) {
        return !MovieStatus.STOPPED.name().equals(status);
    }

    /** Gọi ở mọi lần lưu, không chỉ khi đổi trạng thái: lưu lại phim là sửa được cờ bị lệch bên booking. */
    private void syncOnlineSales(UUID id, String before, String after) {
        List<UUID> showtimes = jdbc.sql("""
                select id from showtime where movie_id = ? and status = 'ON_SALE' and sales_close_at > ? order by id""")
                .params(id, Sql.ts(clock.instant())).query(UUID.class).list();
        if (showtimes.isEmpty()) {
            return;
        }
        UUID tenant = TenantContext.require();
        boolean enabled = sellsOnline(after);
        try {
            bookingSync.setOnlineSales(tenant, showtimes, enabled);
        } catch (ApiException e) {
            if (sellsOnline(before) == enabled) {
                // Cờ không đổi: booking hỏng thì vẫn cho sửa tên, poster.
                log.warn("Chưa đồng bộ lại được cờ bán online={} của phim {}: {}", enabled, id, e.getCode());
                return;
            }
            // 5xx là không rõ booking đã đổi chưa: trả cờ cũ, kẻo phim không đổi mà khách lại không mua được.
            if (e.getStatus().is5xxServerError()) {
                putBack(id, tenant, showtimes, !enabled);
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "Không đồng bộ được với dịch vụ khác");
        }
    }

    private void putBack(UUID id, UUID tenant, List<UUID> showtimes, boolean enabled) {
        try {
            bookingSync.setOnlineSales(tenant, showtimes, enabled);
        } catch (ApiException e) {
            log.error("Chưa trả được cờ bán online={} của phim {}, cần lưu lại phim: {}", enabled, id, e.getCode());
        }
    }

    /** Gọi trong giao dịch có tenant. */
    public Optional<MovieView> find(UUID id) {
        return jdbc.sql("select * from movie where id = ?").param(id).query(MovieService::map).optional();
    }

    private List<MovieView> query(String status) {
        if (status == null || status.isBlank()) {
            return jdbc.sql("select * from movie order by created_at desc").query(MovieService::map).list();
        }
        return jdbc.sql("select * from movie where status = ? order by created_at desc").param(status).query(MovieService::map).list();
    }

    static MovieView map(ResultSet rs, int i) throws SQLException {
        var date = rs.getDate("release_date");
        return new MovieView(rs.getObject("id", UUID.class), rs.getString("title"), rs.getInt("duration_minutes"),
                rs.getString("age_rating"), Arrays.asList((String[]) rs.getArray("genres").getArray()), rs.getString("language"),
                rs.getString("description"), rs.getString("director"), rs.getString("cast_names"), rs.getString("poster_url"),
                date == null ? null : date.toLocalDate(), rs.getString("status"), rs.getInt("version"));
    }

    private static String[] genres(MovieRequest r) {
        return r.genres() == null ? new String[0] : r.genres().toArray(String[]::new);
    }

    private static String status(MovieRequest r) {
        return r.status() == null ? MovieStatus.COMING_SOON.name() : r.status();
    }

    private static void validate(MovieRequest r) {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (r.title() == null || r.title().isBlank()) {
            fields.put("title", "bắt buộc");
        }
        if (r.durationMinutes() == null || r.durationMinutes() < 1 || r.durationMinutes() > 400) {
            fields.put("durationMinutes", "từ 1 đến 400 phút");
        }
        if (r.ageRating() == null || Arrays.stream(AgeRating.values()).noneMatch(a -> a.name().equals(r.ageRating()))) {
            fields.put("ageRating", "P, K, T13, T16 hoặc T18");
        }
        if (r.status() != null && Arrays.stream(MovieStatus.values()).noneMatch(s -> s.name().equals(r.status()))) {
            fields.put("status", "không hợp lệ");
        }
        if (!fields.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thông tin phim chưa hợp lệ", Map.of("fields", fields));
        }
    }
}
