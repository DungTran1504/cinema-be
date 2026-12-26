package com.cinema.booking.admin;

import com.cinema.booking.security.StaffAccess;
import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.time.CinemaTime;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/booking/admin/reports")
public class ReportController {

    public record ShowtimeFill(UUID showtimeId, String movieTitle, String roomName, Instant startsAt, long sold, long held, long available,
                               long total, String salesStatus, String format, String language, String ageRating, long revenue) {
    }

    /** Cùng thứ tuần trước, tính tới cùng giờ với lúc xem. */
    public record PreviousWeek(LocalDate date, long revenue, long soldSeats, long totalSeats) {
    }

    /** Đơn đã trả tiền nhưng không giữ được ghế; {@code pending}, {@code pendingAmount} = phần chưa hoàn xong. */
    public record NoSeatOrders(long orders, long pending, long amount, long pendingAmount, String latestCode) {
    }

    public record Summary(long revenue, long ticketsOnline, long ticketsCounter, List<ShowtimeFill> showtimes, PreviousWeek previous,
                          long onSale, long onSaleNextDay, NoSeatOrders noSeat, Instant asOf) {
    }

    public record DayRevenue(LocalDate date, long revenue, long online, long counter) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    ReportController(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @GetMapping("/summary")
    @Transactional(readOnly = true)
    public Summary summary(@RequestParam UUID cinemaId, @RequestParam LocalDate date) {
        scope(cinemaId);
        Instant asOf = clock.instant();
        Instant end = CinemaTime.startOfDay(date.plusDays(1));
        var from = Sql.ts(CinemaTime.startOfDay(date));
        var to = Sql.ts(end);
        long revenue = revenue(cinemaId, from, to);
        Map<String, Long> byChannel = new HashMap<>();
        jdbc.sql("""
                        select o.channel, count(*) from ticket t join orders o on o.id = t.order_id
                        where o.cinema_id = ? and o.status = 'PAID' and t.status <> 'VOID' and o.paid_at >= ? and o.paid_at < ? group by o.channel""")
                .params(cinemaId, from, to).query(rs -> {
                    byChannel.put(rs.getString(1), rs.getLong(2));
                });
        var now = Sql.ts(asOf);
        // Doanh thu là truy vấn con: join thẳng orders thì mỗi đơn bị nhân theo số ghế.
        List<ShowtimeFill> showtimes = jdbc.sql("""
                        select s.showtime_id, s.movie_title, s.room_name, s.starts_at, s.format, s.language, s.age_rating,
                               case when s.sales_status = 'ON_SALE' and s.sales_close_at > ? then 'ON_SALE' else 'CLOSED' end as sales_status,
                               (select coalesce(sum(o.amount), 0) from orders o
                                where o.showtime_id = s.showtime_id and o.status = 'PAID') as revenue,
                               count(*) filter (where i.status = 'SOLD') as sold,
                               count(*) filter (where i.status = 'PENDING_PAYMENT' or (i.status = 'HELD' and i.hold_expires_at >= ?)) as held,
                               count(*) filter (where i.status = 'AVAILABLE' or (i.status = 'HELD' and i.hold_expires_at < ?)) as available,
                               count(*) filter (where i.status <> 'BLOCKED') as total
                        from showtime_state s join seat_inventory i on i.showtime_id = s.showtime_id
                        where s.cinema_id = ? and s.starts_at >= ? and s.starts_at < ? and s.sales_status <> 'CANCELLED'
                        group by s.showtime_id order by s.starts_at""")
                .params(now, now, now, cinemaId, from, to)
                .query((rs, i) -> new ShowtimeFill(rs.getObject("showtime_id", UUID.class), rs.getString("movie_title"), rs.getString("room_name"),
                        Sql.instant(rs, "starts_at"), rs.getLong("sold"), rs.getLong("held"), rs.getLong("available"), rs.getLong("total"),
                        rs.getString("sales_status"), rs.getString("format"), rs.getString("language"), rs.getString("age_rating"),
                        rs.getLong("revenue")))
                .list();
        return new Summary(revenue, byChannel.getOrDefault("ONLINE", 0L), byChannel.getOrDefault("COUNTER", 0L), showtimes,
                previousWeek(cinemaId, date.minusDays(7), asOf.isBefore(end) ? asOf : end), onSale(cinemaId, date, asOf),
                onSale(cinemaId, date.plusDays(1), asOf), noSeat(cinemaId, from, to), asOf);
    }

    private long revenue(UUID cinemaId, OffsetDateTime from, OffsetDateTime to) {
        return jdbc.sql("select coalesce(sum(amount), 0) from orders where cinema_id = ? and status = 'PAID' and paid_at >= ? and paid_at < ?")
                .params(cinemaId, from, to).query(Long.class).single();
    }

    /** {@code until} là mốc của tuần này, lùi đúng 7 ngày (giờ VN không đổi giờ mùa). */
    private PreviousWeek previousWeek(UUID cinemaId, LocalDate date, Instant until) {
        var from = Sql.ts(CinemaTime.startOfDay(date));
        var to = Sql.ts(CinemaTime.startOfDay(date.plusDays(1)));
        var cutoff = Sql.ts(until.minus(7, ChronoUnit.DAYS));
        long revenue = revenue(cinemaId, from, cutoff);
        return jdbc.sql("""
                        with shows as (
                            select showtime_id from showtime_state
                            where cinema_id = ? and starts_at >= ? and starts_at < ? and sales_status <> 'CANCELLED')
                        select (select count(*) from shows s join ticket t on t.showtime_id = s.showtime_id join orders o on o.id = t.order_id
                                where t.status <> 'VOID' and o.paid_at < ?) as sold,
                               (select count(*) from shows s join seat_inventory i on i.showtime_id = s.showtime_id
                                where i.status <> 'BLOCKED') as total""")
                .params(cinemaId, from, to, cutoff)
                .query((rs, i) -> new PreviousWeek(date, revenue, rs.getLong("sold"), rs.getLong("total")))
                .single();
    }

    private long onSale(UUID cinemaId, LocalDate date, Instant now) {
        return jdbc.sql("""
                        select count(*) from showtime_state
                        where cinema_id = ? and starts_at >= ? and starts_at < ? and sales_status = 'ON_SALE' and sales_close_at > ?""")
                .params(cinemaId, Sql.ts(CinemaTime.startOfDay(date)), Sql.ts(CinemaTime.startOfDay(date.plusDays(1))), Sql.ts(now))
                .query(Long.class).single();
    }

    /** Đơn đã hoàn tính theo ngày hoàn, có paid_at là đơn rạp hủy nên bỏ; đơn chưa hoàn thì ngày nào cũng còn, và đứng trước. */
    private NoSeatOrders noSeat(UUID cinemaId, OffsetDateTime from, OffsetDateTime to) {
        return jdbc.sql("""
                        select count(*) as orders, count(*) filter (where status = 'PAID_NO_SEAT') as pending,
                               coalesce(sum(amount), 0) as amount,
                               coalesce(sum(amount) filter (where status = 'PAID_NO_SEAT'), 0) as pending_amount,
                               (array_agg(code order by status = 'PAID_NO_SEAT' desc, updated_at desc))[1] as latest_code
                        from orders
                        where cinema_id = ? and status in ('PAID_NO_SEAT', 'REFUNDED') and updated_at < ?
                          and (status = 'PAID_NO_SEAT' or (paid_at is null and updated_at >= ?))""")
                .params(cinemaId, to, from)
                .query((rs, i) -> new NoSeatOrders(rs.getLong("orders"), rs.getLong("pending"), rs.getLong("amount"),
                        rs.getLong("pending_amount"), rs.getString("latest_code")))
                .single();
    }

    @GetMapping("/revenue-7d")
    @Transactional(readOnly = true)
    public List<DayRevenue> revenue7d(@RequestParam UUID cinemaId) {
        scope(cinemaId);
        LocalDate today = CinemaTime.businessDate(clock.instant());
        LocalDate first = today.minusDays(6);
        Map<LocalDate, DayRevenue> sums = new HashMap<>();
        jdbc.sql("""
                        select (paid_at at time zone 'Asia/Ho_Chi_Minh')::date as d,
                               coalesce(sum(amount) filter (where channel = 'ONLINE'), 0) as online,
                               coalesce(sum(amount) filter (where channel = 'COUNTER'), 0) as counter
                        from orders
                        where cinema_id = ? and status = 'PAID' and paid_at >= ? and paid_at < ? group by d""")
                .params(cinemaId, Sql.ts(CinemaTime.startOfDay(first)), Sql.ts(CinemaTime.startOfDay(today.plusDays(1))))
                .query(rs -> {
                    LocalDate d = rs.getObject("d", LocalDate.class);
                    long online = rs.getLong("online");
                    long counter = rs.getLong("counter");
                    sums.put(d, new DayRevenue(d, online + counter, online, counter));
                });
        List<DayRevenue> result = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(today); d = d.plusDays(1)) {
            result.add(sums.getOrDefault(d, new DayRevenue(d, 0, 0, 0)));
        }
        return result;
    }

    private static void scope(UUID cinemaId) {
        CinemaPrincipal p = StaffAccess.requireAny(StaffAccess.MANAGERS);
        if (!p.canAccessCinema(cinemaId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền ở cụm rạp này");
        }
    }
}
