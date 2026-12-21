package com.cinema.booking.inventory;

import com.cinema.booking.seatmap.SeatChange;
import com.cinema.booking.seatmap.SeatsChanged;
import com.cinema.booking.seatmap.ShowtimeLock;
import com.cinema.booking.tenant.TenantRefRepository;
import com.cinema.common.db.Sql;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryService {

    private final JdbcClient jdbc;
    private final JdbcTemplate template;
    private final TenantRefRepository tenants;
    private final Clock clock;
    private final ShowtimeLock lock;
    private final ApplicationEventPublisher events;

    public InventoryService(JdbcClient jdbc, JdbcTemplate template, TenantRefRepository tenants, Clock clock, ShowtimeLock lock,
                            ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.template = template;
        this.tenants = tenants;
        this.clock = clock;
        this.lock = lock;
        this.events = events;
    }

    /** Mở bán: chụp lại ghế + giá. Gọi lại khi đã có thì không đổi gì. Cần TenantContext = rạp của suất. */
    @Transactional
    public void open(UUID showtimeId, InventoryPayload p) {
        if (jdbc.sql("select count(*) from showtime_state where showtime_id = ?").param(showtimeId).query(Long.class).single() > 0) {
            return;
        }
        tenants.get(p.tenantId());
        jdbc.sql("""
                insert into showtime_state (showtime_id, tenant_id, cinema_id, cinema_name, room_name, movie_title, starts_at, sales_close_at,
                                            rows, cols, row_labels, format, language, age_rating, poster_url)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(showtimeId, p.tenantId(), p.cinemaId(), p.cinemaName(), p.roomName(), p.movieTitle(), Sql.ts(p.startsAt()),
                        Sql.ts(p.salesCloseAt()), p.rows(), p.cols(), (p.rowLabels() == null ? List.<String>of() : p.rowLabels()).toArray(String[]::new),
                        p.format(), p.language(), p.ageRating(), p.posterUrl())
                .update();
        List<Object[]> rows = new ArrayList<>();
        var now = Sql.ts(clock.instant());
        for (var s : p.seats()) {
            rows.add(new Object[] {p.tenantId(), showtimeId, s.seatId(), s.label(), s.type().name(), s.price(),
                    s.blocked() ? SeatStatus.BLOCKED.name() : SeatStatus.AVAILABLE.name(), now, s.row(), s.col(), s.span() == 0 ? 1 : s.span()});
        }
        template.batchUpdate("""
                insert into seat_inventory (tenant_id, showtime_id, seat_id, seat_label, seat_type, price, status, updated_at,
                                            row_idx, col_idx, col_span)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", rows);
    }

    /** Hủy suất: chỉ khi chưa có vé/đơn chờ trả; ghế đang giữ được nhả và lượt giữ hết hiệu lực. */
    @Transactional
    public void cancel(UUID showtimeId) {
        TenantContext.require();
        lock.lock(showtimeId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất"));
        long taken = jdbc.sql("select count(*) from seat_inventory where showtime_id = ? and status in ('SOLD', 'PENDING_PAYMENT')")
                .param(showtimeId).query(Long.class).single();
        if (taken > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "HAS_TICKETS", "Suất đã có vé hoặc đang có khách thanh toán");
        }
        var now = Sql.ts(clock.instant());
        List<UUID> freed = jdbc.sql("""
                        update seat_inventory set status = 'AVAILABLE', held_by = null, hold_id = null, hold_expires_at = null, updated_at = ?
                        where showtime_id = ? and status = 'HELD' returning seat_id""")
                .params(now, showtimeId).query(UUID.class).list();
        jdbc.sql("update hold set status = 'EXPIRED' where showtime_id = ? and status = 'ACTIVE'").param(showtimeId).update();
        jdbc.sql("update showtime_state set sales_status = 'CANCELLED' where showtime_id = ?").param(showtimeId).update();
        // Luôn phát (kể cả không ghế nào đổi) để client biết suất đã ngừng bán.
        events.publishEvent(new SeatsChanged(showtimeId, lock.next(showtimeId), freed.stream().map(id -> new SeatChange(id, SeatStatus.AVAILABLE, null)).toList()));
    }
}
