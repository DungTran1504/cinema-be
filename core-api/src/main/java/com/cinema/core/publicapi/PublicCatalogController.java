package com.cinema.core.publicapi;

import com.cinema.common.tenant.TenantContext;
import com.cinema.core.cinema.CinemaView;
import com.cinema.core.movie.MovieService;
import com.cinema.core.movie.MovieView;
import com.cinema.core.security.Access;
import com.cinema.core.showtime.ShowtimeService;
import com.cinema.core.showtime.ShowtimeStatus;
import com.cinema.core.showtime.ShowtimeView;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/public")
class PublicCatalogController {

    record TenantInfo(String name, String slug, String logoUrl, String brandColor, int maxSeatsPerHold,
                      boolean onlineSalesEnabled, boolean locked) {
    }

    record ShowtimeDetail(UUID id, MovieView movie, UUID cinemaId, String cinemaName, String roomName, Instant startsAt,
                          Instant endsAt, Instant salesCloseAt, String format, String language, String status, Map<String, Long> prices) {
    }

    private final JdbcClient jdbc;
    private final MovieService movies;
    private final ShowtimeService showtimes;

    PublicCatalogController(JdbcClient jdbc, MovieService movies, ShowtimeService showtimes) {
        this.jdbc = jdbc;
        this.movies = movies;
        this.showtimes = showtimes;
    }

    @GetMapping("/tenant")
    TenantInfo tenant() {
        return jdbc.sql("""
                select name, slug, logo_url, brand_color, max_seats_per_hold, status = 'LOCKED' as locked,
                       online_sales_enabled and status <> 'LOCKED' as sells_online
                from tenant where id = ?""").param(TenantContext.require())
                .query((rs, i) -> new TenantInfo(rs.getString("name"), rs.getString("slug"), rs.getString("logo_url"),
                        rs.getString("brand_color"), rs.getInt("max_seats_per_hold"), rs.getBoolean("sells_online"),
                        rs.getBoolean("locked")))
                .optional().orElseThrow(Access::notFound);
    }

    @GetMapping("/cinemas")
    @Transactional(readOnly = true)
    public List<CinemaView> cinemas() {
        TenantContext.require();
        // Tính cả suất đã qua giờ: cụm đang hoạt động không biến mất khi chưa kịp mở lịch tuần sau.
        return jdbc.sql("""
                select c.id, c.name, c.address, c.opening_hours from cinema c
                where exists (select 1 from showtime s where s.cinema_id = c.id and s.status = 'ON_SALE') order by c.created_at""")
                .query((rs, i) -> new CinemaView(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("address"),
                        rs.getString("opening_hours"))).list();
    }

    @GetMapping("/movies")
    List<MovieView> movies(@RequestParam(required = false) String status) {
        return movies.listPublic(status);
    }

    @GetMapping("/movies/{id}")
    MovieView movie(@PathVariable UUID id) {
        return movies.getPublic(id);
    }

    @GetMapping("/showtimes")
    List<ShowtimeView> showtimes(@RequestParam UUID cinemaId, @RequestParam LocalDate date, @RequestParam(required = false) UUID movieId) {
        return showtimes.listPublic(cinemaId, date, movieId);
    }

    @GetMapping("/showtimes/{id}")
    @Transactional(readOnly = true)
    public ShowtimeDetail showtime(@PathVariable UUID id) {
        ShowtimeView s = showtimes.getPublic(id);
        String cinemaName = jdbc.sql("select name from cinema where id = ?").param(s.cinemaId()).query(String.class).single();
        MovieView movie = movies.find(s.movieId()).orElseThrow(Access::notFound);
        String status = MovieService.sellsOnline(movie.status()) ? s.status() : ShowtimeStatus.CLOSED.name();
        return new ShowtimeDetail(s.id(), movie, s.cinemaId(), cinemaName, s.roomName(), s.startsAt(), s.endsAt(), s.salesCloseAt(),
                s.format(), s.language(), status, s.prices());
    }
}
