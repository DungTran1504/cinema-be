package com.cinema.booking.inventory;

import com.cinema.booking.seatmap.SeatChange;
import com.cinema.booking.seatmap.SeatsChanged;
import com.cinema.booking.seatmap.ShowtimeLock;
import com.cinema.booking.tenant.TenantRefRepository;
import com.cinema.common.db.Sql;
import com.cinema.common.domain.SeatType;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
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

    private static final String SNAPSHOT = "cinema_id, cinema_name, room_name, movie_title, starts_at, sales_close_at, rows, cols, row_labels, "
            + "format, language, age_rating, poster_url";
    private static final String SNAPSHOT_PARAMS = "?, ?, ?, ?, ?, ?, ?, ?, ?::text[], ?, ?, ?, ?";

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

    /**
     * Mở bán: chụp lại ghế + giá. Gọi lại y hệt thì không đổi gì; suất nháp đã sửa sau lần mở mất phản hồi thì thay
     * bản chụp, trừ khi đã có người lấy ghế. Cần TenantContext = rạp của suất.
     */
    @Transactional
    public void open(UUID showtimeId, InventoryPayload p) {
        tenants.get(p.tenantId());
        List<Object> state = Arrays.asList(p.cinemaId(), p.cinemaName(), p.roomName(), p.movieTitle(), Sql.ts(p.startsAt()),
                Sql.ts(p.salesCloseAt()), p.rows(), p.cols(), (p.rowLabels() == null ? List.<String>of() : p.rowLabels()).toArray(String[]::new),
                p.format(), p.language(), p.ageRating(), p.posterUrl());
        List<InventoryPayload.InventorySeat> seats = p.seats().stream().map(s -> s.span() == 0
                ? new InventoryPayload.InventorySeat(s.seatId(), s.label(), s.type(), s.price(), s.blocked(), s.row(), s.col(), 1) : s).toList();
        boolean onlineSales = !Boolean.FALSE.equals(p.onlineSales());
        int inserted = jdbc.sql("insert into showtime_state (showtime_id, tenant_id, online_sales, " + SNAPSHOT + ") values (?, ?, ?, "
                        + SNAPSHOT_PARAMS + ") on conflict (showtime_id) do nothing")
                .param(showtimeId).param(p.tenantId()).param(onlineSales).params(state).update();
        if (inserted > 0) {
            insertSeats(showtimeId, p.tenantId(), seats);
            return;
        }
        lock.lock(showtimeId).orElseThrow(InventoryService::notFound);
        // Ngoài bản chụp: chỉ khác cờ thì không dựng lại ghế, không vướng ghế đang giữ.
        jdbc.sql("update showtime_state set online_sales = ? where showtime_id = ?").params(onlineSales, showtimeId).update();
        if (unchanged(showtimeId, state, seats)) {
            return;
        }
        if (countSeats(showtimeId, "'HELD', 'SOLD', 'PENDING_PAYMENT'") > 0) {
            throw hasTickets();
        }
        jdbc.sql("update showtime_state set (" + SNAPSHOT + ") = row(" + SNAPSHOT_PARAMS + "), sales_status = 'ON_SALE' where showtime_id = ?")
                .params(state).param(showtimeId).update();
        jdbc.sql("delete from seat_inventory where showtime_id = ?").param(showtimeId).update();
        insertSeats(showtimeId, p.tenantId(), seats);
        events.publishEvent(new SeatsChanged(showtimeId, lock.next(showtimeId), List.of()));
    }

    /** Bật/tắt bán online của nhiều suất; id lạ hoặc của rạp khác thì bỏ qua (RLS). */
    @Transactional
    public void setOnlineSales(List<UUID> showtimeIds, boolean enabled) {
        TenantContext.require();
        UUID[] ids = showtimeIds.toArray(UUID[]::new);
        // Khóa theo thứ tự id: hai lời gọi cùng danh sách chạy song song không khóa chéo nhau.
        jdbc.sql("select showtime_id from showtime_state where showtime_id = any(?) order by showtime_id for update").param(ids)
                .query(UUID.class).list();
        jdbc.sql("update showtime_state set online_sales = ? where showtime_id = any(?)").params(enabled, ids).update();
    }

    private boolean unchanged(UUID showtimeId, List<Object> state, List<InventoryPayload.InventorySeat> seats) {
        boolean sameState = jdbc.sql("select count(*) from showtime_state where showtime_id = ? and sales_status = 'ON_SALE' and row("
                        + SNAPSHOT + ") is not distinct from row(" + SNAPSHOT_PARAMS + ")")
                .param(showtimeId).params(state).query(Long.class).single() > 0;
        return sameState && new HashSet<>(seats).equals(new HashSet<>(jdbc.sql("select * from seat_inventory where showtime_id = ?")
                .param(showtimeId)
                .query((rs, i) -> new InventoryPayload.InventorySeat(rs.getObject("seat_id", UUID.class), rs.getString("seat_label"),
                        SeatType.valueOf(rs.getString("seat_type")), rs.getLong("price"), SeatStatus.BLOCKED.name().equals(rs.getString("status")),
                        rs.getInt("row_idx"), rs.getInt("col_idx"), rs.getInt("col_span")))
                .list()));
    }

    private void insertSeats(UUID showtimeId, UUID tenantId, List<InventoryPayload.InventorySeat> seats) {
        List<Object[]> rows = new ArrayList<>();
        var now = Sql.ts(clock.instant());
        for (var s : seats) {
            rows.add(new Object[] {tenantId, showtimeId, s.seatId(), s.label(), s.type().name(), s.price(),
                    s.blocked() ? SeatStatus.BLOCKED.name() : SeatStatus.AVAILABLE.name(), now, s.row(), s.col(), s.span()});
        }
        template.batchUpdate("""
                insert into seat_inventory (tenant_id, showtime_id, seat_id, seat_label, seat_type, price, status, updated_at,
                                            row_idx, col_idx, col_span)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", rows);
    }

    private long countSeats(UUID showtimeId, String statuses) {
        return jdbc.sql("select count(*) from seat_inventory where showtime_id = ? and status in (" + statuses + ")")
                .param(showtimeId).query(Long.class).single();
    }

    /** Hủy suất: chỉ khi chưa có vé/đơn chờ trả; ghế đang giữ được nhả và lượt giữ hết hiệu lực. */
    @Transactional
    public void cancel(UUID showtimeId) {
        TenantContext.require();
        lock.lock(showtimeId).orElseThrow(InventoryService::notFound);
        if (countSeats(showtimeId, "'SOLD', 'PENDING_PAYMENT'") > 0) {
            throw hasTickets();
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

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất");
    }

    private static ApiException hasTickets() {
        return new ApiException(HttpStatus.CONFLICT, "HAS_TICKETS", "Suất đã có vé hoặc đang có khách thanh toán");
    }
}
