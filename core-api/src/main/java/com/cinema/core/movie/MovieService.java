package com.cinema.core.movie;

import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.security.Access;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MovieService {

    private final JdbcClient jdbc;

    public MovieService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<MovieView> list(String status) {
        Access.requireAny(Access.STAFF);
        return query(status);
    }

    @Transactional(readOnly = true)
    public List<MovieView> listPublic(String status) {
        TenantContext.require();
        return query(status).stream().filter(m -> !m.status().equals(MovieStatus.STOPPED.name())).toList();
    }

    @Transactional(readOnly = true)
    public MovieView getPublic(UUID id) {
        TenantContext.require();
        return find(id).filter(m -> !m.status().equals(MovieStatus.STOPPED.name())).orElseThrow(Access::notFound);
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
        Access.requireAny(Access.MANAGERS);
        find(id).orElseThrow(Access::notFound);
        validate(r);
        jdbc.sql("""
                update movie set title = ?, duration_minutes = ?, age_rating = ?, genres = ?, language = ?, description = ?,
                                 director = ?, cast_names = ?, poster_url = ?, release_date = ?, status = ?
                where id = ?""")
                .params(r.title(), r.durationMinutes(), r.ageRating(), genres(r), r.language(), r.description(), r.director(),
                        r.castNames(), r.posterUrl(), r.releaseDate(), status(r), id)
                .update();
        return find(id).orElseThrow();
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
                date == null ? null : date.toLocalDate(), rs.getString("status"));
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
