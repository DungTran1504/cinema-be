package com.cinema.booking.counter;

import com.cinema.booking.hold.HoldOwner;
import com.cinema.booking.hold.HoldService;
import com.cinema.booking.order.OrderFinalizer;
import com.cinema.booking.order.OrderService;
import com.cinema.booking.order.OrderView;
import com.cinema.booking.order.OrderViews;
import com.cinema.booking.order.PaymentMethod;
import com.cinema.common.db.Sql;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CounterSaleService {

    private record SeatRow(UUID seatId, String label, long price) {
    }

    private final JdbcClient jdbc;
    private final HoldService holds;
    private final OrderFinalizer finalizer;
    private final OrderService orders;
    private final OrderViews views;
    private final Clock clock;

    public CounterSaleService(JdbcClient jdbc, HoldService holds, OrderFinalizer finalizer, OrderService orders, OrderViews views, Clock clock) {
        this.jdbc = jdbc;
        this.holds = holds;
        this.finalizer = finalizer;
        this.orders = orders;
        this.views = views;
        this.clock = clock;
    }

    /** Thu tiền tại quầy: trong một giao dịch, ghế đang giữ → SOLD, xuất vé, đơn PAID. */
    @Transactional
    public OrderView confirm(UUID holdId, PaymentMethod method, UUID cashierId) {
        if (method != PaymentMethod.CASH && method != PaymentMethod.CARD) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Tại quầy chỉ thu tiền mặt hoặc thẻ",
                    Map.of("fields", Map.of("paymentMethod", "CASH hoặc CARD")));
        }
        UUID tenantId = TenantContext.require();
        HoldService.HoldRow h = holds.verified(holdId, new HoldOwner.Counter(cashierId));
        var locked = finalizer.lockSale(h.showtimeId());
        jdbc.sql("select id from hold where id = ? for update").param(holdId).query(UUID.class).single();
        h = holds.verified(holdId, new HoldOwner.Counter(cashierId));
        // Mất phản hồi rồi bấm lại: trả đúng đơn đã thu tiền, kể cả khi suất đã ngừng bán.
        if (h.status().equals("CONVERTED")) {
            var sold = jdbc.sql("select id from orders where hold_id = ? and channel = 'COUNTER' and status = 'PAID'")
                    .param(holdId).query(UUID.class).optional();
            if (sold.isPresent()) {
                return views.load(sold.get());
            }
        }
        if (!"ON_SALE".equals(locked.salesStatus())) {
            throw OrderFinalizer.salesClosed();
        }
        Instant now = clock.instant();
        if (!h.status().equals("ACTIVE") || !h.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.GONE, "HOLD_EXPIRED", "Lượt giữ ghế đã hết hạn");
        }
        List<SeatRow> seats = jdbc.sql("select seat_id, seat_label, price from seat_inventory where hold_id = ? and status = 'HELD'")
                .param(holdId).query((rs, i) -> new SeatRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3))).list();
        if (seats.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Chưa chọn ghế");
        }
        UUID orderId = UUID.randomUUID();
        UUID cinemaId = jdbc.sql("select cinema_id from showtime_state where showtime_id = ?").param(h.showtimeId()).query(UUID.class).single();
        jdbc.sql("""
                insert into orders (id, tenant_id, code, showtime_id, cinema_id, hold_id, channel, status, amount, payment_method, created_by,
                                    created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, 'COUNTER', 'PENDING_PAYMENT', ?, ?, ?, ?, ?)""")
                .params(orderId, tenantId, orders.uniqueCode(tenantId), h.showtimeId(), cinemaId, holdId,
                        seats.stream().mapToLong(SeatRow::price).sum(), method.name(), cashierId, Sql.ts(now), Sql.ts(now))
                .update();
        for (SeatRow s : seats) {
            jdbc.sql("insert into order_seat (tenant_id, order_id, seat_id, seat_label, price) values (?, ?, ?, ?, ?)")
                    .params(tenantId, orderId, s.seatId(), s.label(), s.price()).update();
        }
        if (!finalizer.sell(finalizer.lockOrder(orderId))) {
            throw new ApiException(HttpStatus.CONFLICT, "SEAT_UNAVAILABLE", "Ghế không còn giữ được");
        }
        return views.load(orderId);
    }
}
