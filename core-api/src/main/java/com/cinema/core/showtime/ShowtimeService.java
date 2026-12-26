package com.cinema.core.showtime;

import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.time.CinemaTime;
import com.cinema.common.web.ApiException;
import com.cinema.core.cinema.CinemaService;
import com.cinema.core.cinema.SeatRow;
import com.cinema.core.movie.MovieService;
import com.cinema.core.movie.MovieView;
import com.cinema.core.price.PriceService;
import com.cinema.core.security.Access;
import com.cinema.core.sync.BookingSync;
import com.cinema.core.sync.InventoryPayload;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ShowtimeService {

    public static final Duration CLEANUP = Duration.ofMinutes(15);
    public static final Duration SALES_AFTER_START = Duration.ofMinutes(15);
    private static final Set<String> FORMATS = Set.of("2D", "3D");
    private static final Set<String> LANGUAGES = Set.of("SUB", "DUB");

    private static final String SELECT = """
            select s.*, r.name as room_name, m.title as movie_title from showtime s
            join room r on r.id = s.room_id join movie m on m.id = s.movie_id""";

    private final JdbcClient jdbc;
    private final CinemaService cinemas;
    private final MovieService movies;
    private final PriceService prices;
    private final BookingSync bookingSync;
    private final Clock clock;
    private final TransactionTemplate itemTx;

    public ShowtimeService(JdbcClient jdbc, CinemaService cinemas, MovieService movies, PriceService prices, BookingSync bookingSync,
                           Clock clock, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.cinemas = cinemas;
        this.movies = movies;
        this.prices = prices;
        this.bookingSync = bookingSync;
        this.clock = clock;
        this.itemTx = new TransactionTemplate(txManager);
        this.itemTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(readOnly = true)
    public List<ShowtimeView> list(UUID cinemaId, LocalDate date) {
        CinemaPrincipal p = Access.requireAny(Access.STAFF);
        Access.requireCinema(p, cinemaId);
        return byDay(cinemaId, date, false);
    }

    /** Suất đang/đã bán của một ngày nghiệp vụ, cho trang khách; bỏ suất của phim ngừng chiếu (chỉ bán ở quầy). */
    @Transactional(readOnly = true)
    public List<ShowtimeView> listPublic(UUID cinemaId, LocalDate date, UUID movieId) {
        TenantContext.require();
        return byDay(cinemaId, date, true).stream().filter(s -> movieId == null || s.movieId().equals(movieId)).toList();
    }

    @Transactional(readOnly = true)
    public ShowtimeView getPublic(UUID id) {
        TenantContext.require();
        ShowtimeView v = find(id);
        if (!v.status().equals(ShowtimeStatus.ON_SALE.name()) && !v.status().equals(ShowtimeStatus.CLOSED.name())) {
            throw Access.notFound();
        }
        return v;
    }

    @Transactional
    public ShowtimeView create(CreateShowtimeRequest r) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        validate(r);
        UUID cinemaId = roomCinema(r.roomId());
        Access.requireCinema(p, cinemaId);
        MovieView movie = movies.find(r.movieId()).orElseThrow(Access::notFound);
        Map<String, Long> price = new LinkedHashMap<>(prices.prices(cinemaId));
        if (r.prices() != null) {
            price.putAll(r.prices());
        }
        UUID id = UUID.randomUUID();
        Instant start = r.startsAt().toInstant();
        insert(id, cinemaId, r.roomId(), movie, start, r.format(), r.language(), price);
        return find(id);
    }

    @Transactional
    public ShowtimeView update(UUID id, CreateShowtimeRequest r) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        ShowtimeView current = find(id);
        Access.requireCinema(p, current.cinemaId());
        if (!current.status().equals(ShowtimeStatus.DRAFT.name())) {
            throw notDraft();
        }
        validate(r);
        UUID cinemaId = roomCinema(r.roomId());
        Access.requireCinema(p, cinemaId);
        MovieView movie = movies.find(r.movieId()).orElseThrow(Access::notFound);
        Map<String, Long> price = new LinkedHashMap<>(current.prices());
        if (r.prices() != null) {
            price.putAll(r.prices());
        }
        Instant start = r.startsAt().toInstant();
        int updated;
        try {
            updated = jdbc.sql("""
                    update showtime set cinema_id = ?, room_id = ?, movie_id = ?, starts_at = ?, ends_at = ?, sales_close_at = ?,
                                        format = ?, language = ?, price_normal = ?, price_vip = ?, price_couple = ?
                    where id = ? and status = 'DRAFT'""")
                    .params(cinemaId, r.roomId(), movie.id(), Sql.ts(start), Sql.ts(end(start, movie)), Sql.ts(start.plus(SALES_AFTER_START)),
                            r.format(), r.language(), price.get("NORMAL"), price.get("VIP"), price.get("COUPLE"), id)
                    .update();
        } catch (DataIntegrityViolationException e) {
            throw translate(e);
        }
        if (updated == 0) {
            throw notDraft();
        }
        return find(id);
    }

    public List<OpenResult> open(List<UUID> ids) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        UUID tenant = TenantContext.require();
        List<OpenResult> results = new ArrayList<>();
        for (UUID id : ids) {
            try {
                itemTx.executeWithoutResult(s -> openOne(p, tenant, id));
                results.add(new OpenResult(id, true, null));
            } catch (ApiException e) {
                results.add(new OpenResult(id, false, e.getCode()));
            }
        }
        return results;
    }

    @Transactional
    public ShowtimeView cancel(UUID id) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        ShowtimeView v = find(id);
        Access.requireCinema(p, v.cinemaId());
        String status = jdbc.sql("select status from showtime where id = ? for update").param(id).query(String.class).single();
        if (!status.equals(ShowtimeStatus.CANCELLED.name())) {
            cancelInBooking(id, status);
        }
        jdbc.sql("update showtime set status = 'CANCELLED' where id = ?").param(id).update();
        return find(id);
    }

    /** Suất nháp vẫn phải báo: lần mở bán mất phản hồi có thể đã tạo suất bên booking. */
    private void cancelInBooking(UUID id, String status) {
        try {
            bookingSync.cancelShowtime(id);
        } catch (ApiException e) {
            if (!status.equals(ShowtimeStatus.DRAFT.name()) || !e.getCode().equals("NOT_FOUND")) {
                throw e;
            }
        }
    }

    public List<CopyResult> copy(UUID cinemaId, LocalDate from, LocalDate to) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        Map<String, Object> fields = new LinkedHashMap<>();
        if (cinemaId == null) {
            fields.put("cinemaId", "bắt buộc");
        }
        if (from == null) {
            fields.put("fromDate", "bắt buộc");
        }
        if (to == null) {
            fields.put("toDate", "bắt buộc");
        }
        if (!fields.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thông tin sao chép chưa hợp lệ", Map.of("fields", fields));
        }
        Access.requireCinema(p, cinemaId);
        List<ShowtimeView> sources = itemTx.execute(s -> byDay(cinemaId, from, false)).stream()
                .filter(v -> !v.status().equals(ShowtimeStatus.CANCELLED.name())).toList();
        List<CopyResult> results = new ArrayList<>();
        for (ShowtimeView src : sources) {
            Instant start = to.atTime(src.startsAt().atZone(CinemaTime.ZONE).toLocalTime()).atZone(CinemaTime.ZONE).toInstant();
            UUID newId = UUID.randomUUID();
            try {
                itemTx.executeWithoutResult(s -> {
                    MovieView movie = movies.find(src.movieId()).orElseThrow(Access::notFound);
                    insert(newId, cinemaId, src.roomId(), movie, start, src.format(), src.language(), src.prices());
                });
                results.add(new CopyResult(src.id(), newId, null));
            } catch (ApiException e) {
                results.add(new CopyResult(src.id(), null, e.getCode()));
            }
        }
        return results;
    }

    private void openOne(CinemaPrincipal p, UUID tenant, UUID id) {
        // Khóa trước rồi mới đọc, để mở bán đúng giờ, phòng, giá vừa sửa.
        String status = jdbc.sql("select status from showtime where id = ? for update").param(id).query(String.class).optional()
                .orElseThrow(Access::notFound);
        ShowtimeView v = find(id);
        Access.requireCinema(p, v.cinemaId());
        if (status.equals(ShowtimeStatus.ON_SALE.name())) {
            return;
        }
        if (!status.equals(ShowtimeStatus.DRAFT.name())) {
            throw new ApiException(HttpStatus.CONFLICT, "SHOWTIME_NOT_DRAFT", "Suất đã hủy");
        }
        // Chặn người đang sửa phòng tới khi mở xong, để tên phòng, khung lưới và ghế cùng một bản.
        jdbc.sql("select id from room where id = ? for share").param(v.roomId()).query(UUID.class).single();
        List<InventoryPayload.InventorySeat> seats = new ArrayList<>();
        for (SeatRow s : cinemas.seatsOf(v.roomId())) {
            seats.add(new InventoryPayload.InventorySeat(s.id(), s.label(), s.type(), v.prices().getOrDefault(s.type().name(), 0L), s.broken(),
                    s.row(), s.col(), s.span()));
        }
        List<String> unpriced = seats.stream().filter(s -> !s.blocked() && s.price() <= 0).map(s -> s.type().name()).distinct()
                .sorted().toList();
        if (!unpriced.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "PRICE_MISSING", "Chưa đặt giá cho loại ghế: " + String.join(", ", unpriced));
        }
        String cinemaName = cinemas.cinema(v.cinemaId()).name();
        var room = cinemas.room(v.roomId());
        var layout = room.layout();
        // Phim đang được chuyển sang ngừng chiếu thì chờ, để không mở lọt một suất còn bán online.
        jdbc.sql("select id from movie where id = ? for share").param(v.movieId()).query(UUID.class).single();
        MovieView movie = movies.find(v.movieId()).orElseThrow(Access::notFound);
        bookingSync.openInventory(id, new InventoryPayload(tenant, v.cinemaId(), cinemaName, room.name(), movie.title(),
                v.startsAt(), v.salesCloseAt(), layout.rows(), layout.cols(), layout.rowLabels(), seats, v.format(), v.language(),
                movie.ageRating(), movie.posterUrl(), MovieService.sellsOnline(movie.status())));
        jdbc.sql("update showtime set status = 'ON_SALE' where id = ?").param(id).update();
    }

    private void insert(UUID id, UUID cinemaId, UUID roomId, MovieView movie, Instant start, String format, String language,
                        Map<String, Long> price) {
        try {
            jdbc.sql("""
                    insert into showtime (id, tenant_id, cinema_id, room_id, movie_id, starts_at, ends_at, sales_close_at, format,
                                          language, price_normal, price_vip, price_couple)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(id, TenantContext.require(), cinemaId, roomId, movie.id(), Sql.ts(start), Sql.ts(end(start, movie)),
                            Sql.ts(start.plus(SALES_AFTER_START)), format, language, price.getOrDefault("NORMAL", 0L),
                            price.getOrDefault("VIP", 0L), price.getOrDefault("COUPLE", 0L))
                    .update();
        } catch (DataIntegrityViolationException e) {
            throw translate(e);
        }
    }

    private List<ShowtimeView> byDay(UUID cinemaId, LocalDate date, boolean publicOnly) {
        Instant from = CinemaTime.startOfDay(date);
        Instant to = CinemaTime.startOfDay(date.plusDays(1));
        String filter = publicOnly ? " and s.status = 'ON_SALE' and m.status <> 'STOPPED'" : "";
        return jdbc.sql(SELECT + " where s.cinema_id = ? and s.starts_at >= ? and s.starts_at < ?" + filter + " order by s.starts_at")
                .params(cinemaId, Sql.ts(from), Sql.ts(to)).query(this::map).list();
    }

    private ShowtimeView find(UUID id) {
        return jdbc.sql(SELECT + " where s.id = ?").param(id).query(this::map).optional().orElseThrow(Access::notFound);
    }

    private UUID roomCinema(UUID roomId) {
        return jdbc.sql("select cinema_id from room where id = ?").param(roomId).query(UUID.class).optional().orElseThrow(Access::notFound);
    }

    private ShowtimeView map(ResultSet rs, int i) throws SQLException {
        Instant close = Sql.instant(rs, "sales_close_at");
        String status = rs.getString("status");
        if (status.equals(ShowtimeStatus.ON_SALE.name()) && clock.instant().isAfter(close)) {
            status = ShowtimeStatus.CLOSED.name();
        }
        Map<String, Long> price = new LinkedHashMap<>();
        price.put("NORMAL", rs.getLong("price_normal"));
        price.put("VIP", rs.getLong("price_vip"));
        price.put("COUPLE", rs.getLong("price_couple"));
        return new ShowtimeView(rs.getObject("id", UUID.class), rs.getObject("cinema_id", UUID.class), rs.getObject("room_id", UUID.class),
                rs.getString("room_name"), rs.getObject("movie_id", UUID.class), rs.getString("movie_title"), Sql.instant(rs, "starts_at"),
                Sql.instant(rs, "ends_at"), close, rs.getString("format"), rs.getString("language"), status, price);
    }

    private static Instant end(Instant start, MovieView movie) {
        return start.plus(Duration.ofMinutes(movie.durationMinutes())).plus(CLEANUP);
    }

    private static void validate(CreateShowtimeRequest r) {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (r.roomId() == null) {
            fields.put("roomId", "bắt buộc");
        }
        if (r.movieId() == null) {
            fields.put("movieId", "bắt buộc");
        }
        if (r.startsAt() == null) {
            fields.put("startsAt", "bắt buộc");
        }
        if (r.format() == null || !FORMATS.contains(r.format())) {
            fields.put("format", "2D hoặc 3D");
        }
        if (r.language() == null || !LANGUAGES.contains(r.language())) {
            fields.put("language", "SUB hoặc DUB");
        }
        if (!fields.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thông tin suất chiếu chưa hợp lệ", Map.of("fields", fields));
        }
    }

    private static ApiException notDraft() {
        return new ApiException(HttpStatus.CONFLICT, "SHOWTIME_NOT_DRAFT", "Chỉ sửa được suất nháp");
    }

    private static RuntimeException translate(DataIntegrityViolationException e) {
        if (e.getMostSpecificCause() instanceof SQLException sql && "23P01".equals(sql.getSQLState())) {
            return new ApiException(HttpStatus.CONFLICT, "SHOWTIME_OVERLAP", "Phòng đã có suất chiếu trùng giờ");
        }
        return e;
    }
}
