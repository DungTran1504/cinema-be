package com.cinema.booking.order;

import com.cinema.booking.inventory.HeldBy;
import com.cinema.booking.inventory.SeatStatus;
import com.cinema.booking.seatmap.SeatChange;
import com.cinema.booking.seatmap.SeatEvents;
import com.cinema.booking.seatmap.ShowtimeLock;
import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Chuyển trạng thái đơn theo kết quả thanh toán (spec §8.3 bước 4). Dùng chung cho webhook, đối soát, bán quầy. */
@Service
public class OrderFinalizer {

    public enum Outcome { APPLIED, NEEDS_REFUND, STALE, AMOUNT_MISMATCH, UNKNOWN_ORDER }

    public record OrderRow(UUID id, UUID tenantId, UUID showtimeId, UUID holdId, String status, long amount, String channel, String code,
                           UUID cinemaId, Instant paidAt) {
    }

    private final JdbcClient jdbc;
    private final ShowtimeLock lock;
    private final SeatEvents events;
    private final Clock clock;
    private final MeterRegistry metrics;

    public OrderFinalizer(JdbcClient jdbc, ShowtimeLock lock, SeatEvents events, Clock clock, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.lock = lock;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Transactional
    public Outcome applyPayment(UUID orderId, String status, long amount) {
        Optional<OrderRow> found = find(orderId);
        if (found.isEmpty()) {
            return Outcome.UNKNOWN_ORDER;
        }
        lockSale(found.get().showtimeId());
        OrderRow o = lockOrder(orderId);
        if (amount != o.amount()) {
            return Outcome.AMOUNT_MISMATCH;
        }
        OrderStatus current = OrderStatus.valueOf(o.status());
        if ("SUCCESS".equals(status)) {
            if (current == OrderStatus.PENDING_PAYMENT || current == OrderStatus.EXPIRED || current == OrderStatus.CANCELLED) {
                return sell(o) ? Outcome.APPLIED : Outcome.NEEDS_REFUND;
            }
            return Outcome.STALE;
        }
        if (("FAILED".equals(status) || "CANCELLED".equals(status)) && current == OrderStatus.PENDING_PAYMENT) {
            cancelToHold(o, "Thanh toán " + ("FAILED".equals(status) ? "thất bại" : "bị hủy"));
            return Outcome.APPLIED;
        }
        return Outcome.STALE;
    }

    /** Kết quả cổng báo. Báo cũ (FAILED tới sau SUCCESS) không ghi đè; chỉ SUCCESS được thay FAILED/CANCELLED. */
    @Transactional
    public void recordPayment(String paymentId, String status) {
        jdbc.sql("""
                        update payment set status = ? where provider_payment_id = ?
                          and (status = 'PENDING' or (? = 'SUCCESS' and status in ('FAILED', 'CANCELLED')))""")
                .params(status, paymentId, status).update();
    }

    /** Hoàn đơn đang chờ thanh toán về lượt giữ (cổng lỗi khi tạo thanh toán). */
    @Transactional
    public void revertPending(UUID orderId, String note) {
        OrderRow o0 = find(orderId).orElseThrow();
        lockSale(o0.showtimeId());
        OrderRow o = lockOrder(orderId);
        if (o.status().equals(OrderStatus.PENDING_PAYMENT.name())) {
            cancelToHold(o, note);
        }
    }

    /** Khách hủy đơn chờ trả để đổi ghế: ghế về lượt giữ (còn hạn) hoặc nhả. Webhook CANCELLED tới sau thành STALE. */
    @Transactional
    public void cancelByCustomer(UUID orderId) {
        OrderRow o0 = find(orderId).orElseThrow();
        lockSale(o0.showtimeId());
        OrderRow o = lockOrder(orderId);
        if (o.status().equals(OrderStatus.PENDING_PAYMENT.name())) {
            cancelToHold(o, "Khách hủy đơn để đổi ghế");
            jdbc.sql("update payment set status = 'CANCELLED' where order_id = ? and status = 'PENDING'").param(orderId).update();
        }
    }

    /** Đơn quá hạn thanh toán và cổng xác nhận chưa trả: hết hạn, nhả ghế. */
    @Transactional
    public void expire(UUID orderId) {
        OrderRow o0 = find(orderId).orElseThrow();
        lockSale(o0.showtimeId());
        OrderRow o = lockOrder(orderId);
        if (!o.status().equals(OrderStatus.PENDING_PAYMENT.name())) {
            return;
        }
        List<UUID> freed = jdbc.sql("""
                        update seat_inventory set status = 'AVAILABLE', held_by = null, hold_id = null, hold_expires_at = null, updated_at = ?
                        where showtime_id = ? and hold_id = ? and status = 'PENDING_PAYMENT' returning seat_id""")
                .params(now(), o.showtimeId(), o.holdId()).query(UUID.class).list();
        jdbc.sql("update hold set status = 'EXPIRED' where id = ?").param(o.holdId()).update();
        setStatus(o, OrderStatus.EXPIRED, "Hết hạn thanh toán");
        publish(o.showtimeId(), freed, SeatStatus.AVAILABLE, null);
    }

    @Transactional
    public void markRefunded(UUID orderId) {
        OrderRow o = lockOrder(orderId);
        if (o.status().equals(OrderStatus.PAID_NO_SEAT.name())) {
            setStatus(o, OrderStatus.REFUNDED, "Đã hoàn tiền tự động");
        } else if (o.status().equals(OrderStatus.REFUND_PENDING.name())) {
            setStatus(o, OrderStatus.REFUNDED, "Đã hoàn tiền qua cổng thanh toán");
        }
    }

    /** Bán đúng các ghế của đơn (all-or-nothing). Không đủ ghế → PAID_NO_SEAT. */
    public boolean sell(OrderRow o) {
        List<UUID> seats = jdbc.sql("select seat_id from order_seat where order_id = ?").param(o.id()).query(UUID.class).list();
        Instant now = clock.instant();
        String sellable = """
                showtime_id = ? and seat_id = any(?) and (
                    status = 'AVAILABLE'
                    or (status = 'HELD' and (hold_expires_at < ? or hold_id = ?))
                    or (status = 'PENDING_PAYMENT' and hold_id = ?))""";
        Object[] params = {o.showtimeId(), seats.toArray(UUID[]::new), Sql.ts(now), o.holdId(), o.holdId()};
        long ok = jdbc.sql("select count(*) from seat_inventory where " + sellable).params(params).query(Long.class).single();
        boolean cancelled = "CANCELLED".equals(jdbc.sql("select sales_status from showtime_state where showtime_id = ?")
                .param(o.showtimeId()).query(String.class).single());
        if (cancelled || ok != seats.size()) {
            List<UUID> freed = jdbc.sql("""
                            update seat_inventory set status = 'AVAILABLE', held_by = null, hold_id = null, hold_expires_at = null, updated_at = ?
                            where showtime_id = ? and hold_id = ? and status = 'PENDING_PAYMENT' returning seat_id""")
                    .params(Sql.ts(now), o.showtimeId(), o.holdId()).query(UUID.class).list();
            setStatus(o, OrderStatus.PAID_NO_SEAT, "Đã thanh toán nhưng ghế đã bị lấy");
            metrics.counter("booking.orders", "status", "PAID_NO_SEAT").increment();
            publish(o.showtimeId(), freed, SeatStatus.AVAILABLE, null);
            return false;
        }
        // Ghế có thể đang mang hold_id của lượt giữ khác đã hết hạn: gán về lượt giữ của đơn.
        jdbc.sql("update seat_inventory set status = 'SOLD', held_by = null, hold_id = ?, hold_expires_at = null, updated_at = ? where "
                        + sellable)
                .params(prepend(o.holdId(), prepend(Sql.ts(now), params))).update();
        jdbc.sql("""
                insert into ticket (id, tenant_id, order_id, showtime_id, seat_id, seat_label, status)
                select gen_random_uuid(), tenant_id, order_id, ?, seat_id, seat_label, 'VALID' from order_seat where order_id = ?""")
                .params(o.showtimeId(), o.id()).update();
        jdbc.sql("update orders set paid_at = ? where id = ?").params(Sql.ts(now), o.id()).update();
        setStatus(o, OrderStatus.PAID, "Đã thanh toán");
        if (o.holdId() != null) {
            jdbc.sql("update hold set status = 'CONVERTED' where id = ?").param(o.holdId()).update();
        }
        metrics.counter("booking.orders", "status", "PAID").increment();
        publish(o.showtimeId(), seats, SeatStatus.SOLD, null);
        return true;
    }

    public Optional<OrderRow> find(UUID orderId) {
        return jdbc.sql("select * from orders where id = ?").param(orderId).query((rs, i) -> new OrderRow(rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class), rs.getObject("showtime_id", UUID.class), rs.getObject("hold_id", UUID.class),
                rs.getString("status"), rs.getLong("amount"), rs.getString("channel"), rs.getString("code"),
                rs.getObject("cinema_id", UUID.class), Sql.instant(rs, "paid_at"))).optional();
    }

    public OrderRow lockOrder(UUID orderId) {
        jdbc.sql("select id from orders where id = ? for update").param(orderId).query(UUID.class).single();
        return find(orderId).orElseThrow();
    }

    /** Khóa suất và trả trạng thái bán để bên gọi kiểm suất còn mở bán. */
    public ShowtimeLock.Locked lockSale(UUID showtimeId) {
        return lock.lock(showtimeId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất"));
    }

    public static ApiException salesClosed() {
        return new ApiException(HttpStatus.CONFLICT, "SALES_CLOSED", "Suất chiếu đã ngừng bán");
    }

    public void setStatus(OrderRow o, OrderStatus status, String note) {
        jdbc.sql("update orders set status = ?, updated_at = ? where id = ?").params(status.name(), now(), o.id()).update();
        jdbc.sql("insert into order_event (id, tenant_id, order_id, status, note, at) values (?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), o.tenantId(), o.id(), status.name(), note, now()).update();
    }

    public void publish(UUID showtimeId, List<UUID> seats, SeatStatus status, HeldBy heldBy) {
        events.changed(showtimeId, seats.stream().map(s -> new SeatChange(s, status, heldBy)).toList());
    }

    private void cancelToHold(OrderRow o, String note) {
        record Hold(String ownerType, Instant expiresAt) {
        }
        Hold h = o.holdId() == null ? null : jdbc.sql("select owner_type, expires_at from hold where id = ? for update").param(o.holdId())
                .query((rs, i) -> new Hold(rs.getString("owner_type"), Sql.instant(rs, "expires_at"))).optional().orElse(null);
        Instant now = clock.instant();
        if (h != null && h.expiresAt().isAfter(now)) {
            List<UUID> back = jdbc.sql("""
                            update seat_inventory set status = 'HELD', hold_expires_at = ?, updated_at = ?
                            where showtime_id = ? and hold_id = ? and status = 'PENDING_PAYMENT' returning seat_id""")
                    .params(Sql.ts(h.expiresAt()), Sql.ts(now), o.showtimeId(), o.holdId()).query(UUID.class).list();
            jdbc.sql("update hold set status = 'ACTIVE' where id = ?").param(o.holdId()).update();
            publish(o.showtimeId(), back, SeatStatus.HELD, HeldBy.valueOf(h.ownerType()));
        } else {
            List<UUID> freed = jdbc.sql("""
                            update seat_inventory set status = 'AVAILABLE', held_by = null, hold_id = null, hold_expires_at = null, updated_at = ?
                            where showtime_id = ? and hold_id = ? and status = 'PENDING_PAYMENT' returning seat_id""")
                    .params(Sql.ts(now), o.showtimeId(), o.holdId()).query(UUID.class).list();
            if (o.holdId() != null) {
                jdbc.sql("update hold set status = 'EXPIRED' where id = ?").param(o.holdId()).update();
            }
            publish(o.showtimeId(), freed, SeatStatus.AVAILABLE, null);
        }
        setStatus(o, OrderStatus.CANCELLED, note);
    }

    private java.time.OffsetDateTime now() {
        return Sql.ts(clock.instant());
    }

    private static Object[] prepend(Object first, Object[] rest) {
        Object[] all = new Object[rest.length + 1];
        all[0] = first;
        System.arraycopy(rest, 0, all, 1, rest.length);
        return all;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy đơn");
    }
}
