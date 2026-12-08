package com.cinema.booking.admin;

import com.cinema.booking.security.StaffAccess;
import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.time.CinemaTime;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
                               long total) {
    }

    public record Summary(long revenue, long ticketsOnline, long ticketsCounter, List<ShowtimeFill> showtimes) {
    }

    public record DayRevenue(LocalDate date, long revenue) {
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
        var from = Sql.ts(CinemaTime.startOfDay(date));
        var to = Sql.ts(CinemaTime.startOfDay(date.plusDays(1)));
        long revenue = jdbc.sql("select coalesce(sum(amount), 0) from orders where cinema_id = ? and status = 'PAID' and paid_at >= ? and paid_at < ?")
                .params(cinemaId, from, to).query(Long.class).single();
        Map<String, Long> byChannel = new HashMap<>();
        jdbc.sql("""
                        select o.channel, count(*) from ticket t join orders o on o.id = t.order_id
                        where o.cinema_id = ? and t.status <> 'VOID' and o.paid_at >= ? and o.paid_at < ? group by o.channel""")
                .params(cinemaId, from, to).query(rs -> {
                    byChannel.put(rs.getString(1), rs.getLong(2));
                });
        var now = Sql.ts(clock.instant());
        List<ShowtimeFill> showtimes = jdbc.sql("""
                        select s.showtime_id, s.movie_title, s.room_name, s.starts_at,
                               count(*) filter (where i.status = 'SOLD') as sold,
                               count(*) filter (where i.status = 'PENDING_PAYMENT' or (i.status = 'HELD' and i.hold_expires_at >= ?)) as held,
                               count(*) filter (where i.status = 'AVAILABLE' or (i.status = 'HELD' and i.hold_expires_at < ?)) as available,
                               count(*) filter (where i.status <> 'BLOCKED') as total
                        from showtime_state s join seat_inventory i on i.showtime_id = s.showtime_id
                        where s.cinema_id = ? and s.starts_at >= ? and s.starts_at < ?
                        group by s.showtime_id, s.movie_title, s.room_name, s.starts_at order by s.starts_at""")
                .params(now, now, cinemaId, from, to)
                .query((rs, i) -> new ShowtimeFill(rs.getObject("showtime_id", UUID.class), rs.getString("movie_title"), rs.getString("room_name"),
                        Sql.instant(rs, "starts_at"), rs.getLong("sold"), rs.getLong("held"), rs.getLong("available"), rs.getLong("total")))
                .list();
        return new Summary(revenue, byChannel.getOrDefault("ONLINE", 0L), byChannel.getOrDefault("COUNTER", 0L), showtimes);
    }

    @GetMapping("/revenue-7d")
    @Transactional(readOnly = true)
    public List<DayRevenue> revenue7d(@RequestParam UUID cinemaId) {
        scope(cinemaId);
        LocalDate today = CinemaTime.businessDate(clock.instant());
        LocalDate first = today.minusDays(6);
        Map<LocalDate, Long> sums = new HashMap<>();
        jdbc.sql("""
                        select (paid_at at time zone 'Asia/Ho_Chi_Minh')::date as d, sum(amount) from orders
                        where cinema_id = ? and status = 'PAID' and paid_at >= ? and paid_at < ? group by d""")
                .params(cinemaId, Sql.ts(CinemaTime.startOfDay(first)), Sql.ts(CinemaTime.startOfDay(today.plusDays(1))))
                .query(rs -> {
                    sums.put(rs.getObject(1, LocalDate.class), rs.getLong(2));
                });
        List<DayRevenue> result = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(today); d = d.plusDays(1)) {
            result.add(new DayRevenue(d, sums.getOrDefault(d, 0L)));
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
