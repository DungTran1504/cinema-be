package com.cinema.booking.admin;

import com.cinema.booking.order.OrderCodes;
import com.cinema.booking.order.OrderStatus;
import com.cinema.booking.order.OrderView;
import com.cinema.booking.order.OrderViews;
import com.cinema.booking.payment.StaffRefundService;
import com.cinema.booking.security.StaffAccess;
import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.text.PhoneNumbers;
import com.cinema.common.time.CinemaTime;
import com.cinema.common.web.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/booking/admin/orders")
public class AdminOrderController {

    /** {@code total}, {@code tickets} đếm trên cả bộ lọc, không chỉ trang này; vé đã hủy không tính. */
    public record Page(List<OrderView> items, long total, long tickets) {
    }

    public record OrderEvent(String status, String note, Instant at) {
    }

    public record Detail(OrderView order, List<OrderEvent> events) {
    }

    public record RefundRequest(String reason) {
    }

    private record Totals(long orders, long tickets) {
    }

    private final JdbcClient jdbc;
    private final OrderViews views;
    private final StaffRefundService refunds;
    private final TransactionTemplate readTx;

    AdminOrderController(JdbcClient jdbc, OrderViews views, StaffRefundService refunds, PlatformTransactionManager tx) {
        this.jdbc = jdbc;
        this.views = views;
        this.refunds = refunds;
        this.readTx = new TransactionTemplate(tx);
        this.readTx.setReadOnly(true);
    }

    /** Đếm và nạp danh sách là nhiều câu: REPEATABLE_READ để cả trang là một thời điểm. */
    @GetMapping
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page list(@RequestParam(required = false) UUID cinemaId, @RequestParam(required = false) LocalDate from,
                     @RequestParam(required = false) LocalDate to, @RequestParam(required = false) UUID showtimeId,
                     @RequestParam(required = false) String channel, @RequestParam(required = false) List<OrderStatus> status,
                     @RequestParam(required = false) Boolean noSeat, @RequestParam(required = false) String q,
                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        CinemaPrincipal p = StaffAccess.requireAny(StaffAccess.ORDER_VIEWERS);
        StringBuilder where = new StringBuilder("where 1 = 1");
        List<Object> params = new ArrayList<>();
        if (cinemaId != null) {
            requireCinema(p, cinemaId);
            where.append(" and cinema_id = ?");
            params.add(cinemaId);
        } else if (!p.cinemaIds().isEmpty()) {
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
        if (status != null && !status.isEmpty()) {
            if (status.contains(null)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
                        Map.of("fields", Map.of("status", "có trạng thái trống")));
            }
            where.append(" and status = any(?)");
            params.add(status.stream().map(Enum::name).toArray(String[]::new));
        }
        if (noSeat != null) {
            where.append(noSeat ? " and " : " and not ").append("(status = 'PAID_NO_SEAT' or (status = 'REFUNDED' and paid_at is null))");
        }
        if (q != null && !q.isBlank()) {
            if (!search(q, where, params)) {
                return new Page(List.of(), 0, 0);
            }
        } else if (Arrays.stream(StaffAccess.MANAGERS).noneMatch(p::has)) {
            // Thu ngân không tìm thì chỉ thấy đơn mình bán.
            where.append(" and created_by = ?");
            params.add(p.userId());
        }
        // Đếm vé qua index theo từng đơn: join thì có lúc quét vé của mọi rạp.
        Totals totals = jdbc.sql("""
                        select count(*) as orders,
                               sum((select count(*) from ticket t where t.order_id = orders.id and t.status <> 'VOID')) as tickets
                        from orders\s""" + where)
                .params(params).query((rs, i) -> new Totals(rs.getLong("orders"), rs.getLong("tickets"))).single();
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(Math.min(Math.max(size, 1), 100));
        pageParams.add(Math.max(page, 0) * (long) Math.min(Math.max(size, 1), 100));
        List<UUID> ids = jdbc.sql("select id from orders " + where + " order by created_at desc, id limit ? offset ?").params(pageParams)
                .query(UUID.class).list();
        return new Page(views.loadAll(ids), totals.orders(), totals.tickets());
    }

    /** Khớp đúng số điện thoại, mã đơn hoặc mã vé, không tìm một phần; false là không hiểu được. */
    private static boolean search(String q, StringBuilder where, List<Object> params) {
        String phone = PhoneNumbers.normalize(q);
        if (phone.matches("0\\d{9}")) {
            where.append(" and phone_normalized = ?");
            params.add(phone);
            return true;
        }
        var typed = OrderCodes.parse(q);
        if (typed.isEmpty()) {
            return false;
        }
        where.append(" and code = ?");
        params.add(typed.get().code());
        if (typed.get().ticketNo() != null) {
            where.append(" and ? between 1 and (select count(*) from ticket t where t.order_id = orders.id)");
            params.add(typed.get().ticketNo());
        }
        return true;
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public Detail detail(@PathVariable UUID id) {
        CinemaPrincipal p = StaffAccess.requireAny(StaffAccess.ORDER_VIEWERS);
        OrderView order = views.load(id);
        requireCinema(p, order.cinemaId());
        List<OrderEvent> events = jdbc.sql("select status, note, at from order_event where order_id = ? order by at").param(id)
                .query((rs, i) -> new OrderEvent(rs.getString("status"), rs.getString("note"), Sql.instant(rs, "at"))).list();
        return new Detail(order, events);
    }

    /** Không @Transactional: bên trong gọi cổng thanh toán. */
    @PostMapping("/{id}/refund")
    public Detail refund(@PathVariable UUID id, @RequestBody RefundRequest r) {
        refunds.refund(id, r.reason(), StaffAccess.requireAny(StaffAccess.MANAGERS));
        return readTx.execute(s -> detail(id));
    }

    private static void requireCinema(CinemaPrincipal p, UUID cinemaId) {
        if (!p.canAccessCinema(cinemaId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền ở cụm rạp này");
        }
    }
}
