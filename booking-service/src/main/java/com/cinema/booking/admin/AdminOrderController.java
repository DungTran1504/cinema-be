package com.cinema.booking.admin;

import com.cinema.booking.order.OrderView;
import com.cinema.booking.order.OrderViews;
import com.cinema.booking.security.StaffAccess;
import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.text.PhoneNumbers;
import com.cinema.common.time.CinemaTime;
import com.cinema.common.web.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/booking/admin/orders")
public class AdminOrderController {

    public record Page(List<OrderView> items, long total) {
    }

    public record OrderEvent(String status, String note, Instant at) {
    }

    public record Detail(OrderView order, List<OrderEvent> events) {
    }

    private final JdbcClient jdbc;
    private final OrderViews views;

    AdminOrderController(JdbcClient jdbc, OrderViews views) {
        this.jdbc = jdbc;
        this.views = views;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public Page list(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                     @RequestParam(required = false) UUID showtimeId, @RequestParam(required = false) String channel,
                     @RequestParam(required = false) String status, @RequestParam(required = false) String q,
                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        CinemaPrincipal p = StaffAccess.requireAny(StaffAccess.ORDER_VIEWERS);
        StringBuilder where = new StringBuilder("where 1 = 1");
        List<Object> params = new ArrayList<>();
        if (!p.cinemaIds().isEmpty()) {
            where.append(" and cinema_id = any(?)");
            params.add(p.cinemaIds().toArray(UUID[]::new));
        }
        if (from != null) {
            where.append(" and created_at >= ?");
            params.add(Sql.ts(CinemaTime.startOfDay(from)));
        }
        if (to != null) {
            where.append(" and created_at < ?");
            params.add(Sql.ts(CinemaTime.startOfDay(to.plusDays(1))));
        }
        if (showtimeId != null) {
            where.append(" and showtime_id = ?");
            params.add(showtimeId);
        }
        if (channel != null) {
            where.append(" and channel = ?");
            params.add(channel);
        }
        if (status != null) {
            where.append(" and status = ?");
            params.add(status);
        }
        if (q != null && !q.isBlank()) {
            where.append(" and (code = ? or phone_normalized = ?)");
            params.add(q.trim().toUpperCase());
            params.add(PhoneNumbers.normalize(q));
        }
        long total = jdbc.sql("select count(*) from orders " + where).params(params).query(Long.class).single();
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(Math.min(Math.max(size, 1), 100));
        pageParams.add(Math.max(page, 0) * (long) Math.min(Math.max(size, 1), 100));
        List<UUID> ids = jdbc.sql("select id from orders " + where + " order by created_at desc limit ? offset ?").params(pageParams)
                .query(UUID.class).list();
        return new Page(ids.stream().map(views::load).toList(), total);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public Detail detail(@PathVariable UUID id) {
        CinemaPrincipal p = StaffAccess.requireAny(StaffAccess.ORDER_VIEWERS);
        OrderView order = views.load(id);
        if (!p.canAccessCinema(order.cinemaId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền ở cụm rạp này");
        }
        List<OrderEvent> events = jdbc.sql("select status, note, at from order_event where order_id = ? order by at").param(id)
                .query((rs, i) -> new OrderEvent(rs.getString("status"), rs.getString("note"), Sql.instant(rs, "at"))).list();
        return new Detail(order, events);
    }
}
