package com.cinema.booking.payment;

import com.cinema.booking.inventory.SeatStatus;
import com.cinema.booking.order.Channel;
import com.cinema.booking.order.OrderFinalizer;
import com.cinema.booking.order.OrderFinalizer.OrderRow;
import com.cinema.booking.order.OrderStatus;
import com.cinema.booking.tenant.TenantRef;
import com.cinema.booking.tenant.TenantRefRepository;
import com.cinema.common.db.Sql;
import com.cinema.common.logging.LogFields;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Chủ rạp, quản lý hủy cả đơn đã bán: vé hết hiệu lực, ghế bán lại được, tiền trả lại khách. */
@Service
public class StaffRefundService {

    private static final Logger log = LoggerFactory.getLogger(StaffRefundService.class);

    private final JdbcClient jdbc;
    private final OrderFinalizer finalizer;
    private final WebhookService webhooks;
    private final TenantRefRepository tenants;
    private final Clock clock;
    private final TransactionTemplate tx;

    public StaffRefundService(JdbcClient jdbc, OrderFinalizer finalizer, WebhookService webhooks, TenantRefRepository tenants, Clock clock,
                              PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.finalizer = finalizer;
        this.webhooks = webhooks;
        this.tenants = tenants;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    /** Đơn đã hủy rồi thì không làm gì: mất phản hồi bấm lại không hoàn hai lần. */
    public void refund(UUID orderId, String reason, CinemaPrincipal staff) {
        String note = note(reason, staff);
        TenantRef tenant = tenants.get(TenantContext.require());
        LogFields.put(LogFields.ORDER, orderId);
        OrderRow cancelled = tx.execute(s -> cancel(orderId, note, staff));
        if (cancelled == null) {
            return;
        }
        log.info("Hủy đơn {}: nhân viên {}, số tiền {}", cancelled.code(), staff.userId(), cancelled.amount());
        // Gọi cổng khi đã nhả hết khóa; cổng hỏng thì đơn ở lại REFUND_PENDING cho job đối soát.
        if (online(cancelled)) {
            webhooks.refund(tenant, orderId);
        }
    }

    /** Đơn vừa hủy; null là đơn đã được hủy từ trước. Thứ tự khóa: suất → đơn → vé. */
    private OrderRow cancel(UUID orderId, String note, CinemaPrincipal staff) {
        OrderRow found = finalizer.find(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy đơn"));
        if (!staff.canAccessCinema(found.cinemaId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền ở cụm rạp này");
        }
        finalizer.lockSale(found.showtimeId());
        OrderRow o = finalizer.lockOrder(orderId);
        OrderStatus status = OrderStatus.valueOf(o.status());
        if (status == OrderStatus.REFUND_PENDING || (status == OrderStatus.REFUNDED && o.paidAt() != null)) {
            return null;
        }
        if (status != OrderStatus.PAID) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_PAID", "Chỉ hủy được đơn đã thanh toán");
        }
        voidTickets(orderId);
        if (!staff.has(Role.TENANT_OWNER) && started(o.showtimeId())) {
            throw new ApiException(HttpStatus.CONFLICT, "SHOWTIME_STARTED", "Suất đã chiếu, chỉ chủ rạp hủy được đơn này");
        }
        List<UUID> freed = jdbc.sql("""
                        update seat_inventory set status = 'AVAILABLE', held_by = null, hold_id = null, hold_expires_at = null, updated_at = ?
                        where showtime_id = ? and hold_id = ? and status = 'SOLD'
                          and seat_id in (select seat_id from order_seat where order_id = ?) returning seat_id""")
                .params(Sql.ts(clock.instant()), o.showtimeId(), o.holdId(), orderId).query(UUID.class).list();
        finalizer.setStatus(o, online(o) ? OrderStatus.REFUND_PENDING : OrderStatus.REFUNDED, note);
        finalizer.publish(o.showtimeId(), freed, SeatStatus.AVAILABLE, null);
        return o;
    }

    /** Có vé đã qua cửa thì bỏ cả giao dịch. Khóa vé theo id trước, cùng thứ tự với CheckinService. */
    private void voidTickets(UUID orderId) {
        int live = jdbc.sql("select id from ticket where order_id = ? and status <> 'VOID' order by id for update").param(orderId)
                .query(UUID.class).list().size();
        int voided = jdbc.sql("update ticket set status = 'VOID' where order_id = ? and status = 'VALID'").param(orderId).update();
        if (voided < live) {
            List<String> used = jdbc.sql("select seat_label from ticket where order_id = ? and status = 'USED' order by seat_label")
                    .param(orderId).query(String.class).list();
            throw new ApiException(HttpStatus.CONFLICT, "TICKET_USED", "Vé " + String.join(", ", used) + " đã soát nên không hủy đơn được",
                    Map.of("seatLabels", used));
        }
    }

    private boolean started(UUID showtimeId) {
        return jdbc.sql("select starts_at <= ? from showtime_state where showtime_id = ?").params(Sql.ts(clock.instant()), showtimeId)
                .query(Boolean.class).single();
    }

    private static boolean online(OrderRow o) {
        return Channel.ONLINE.name().equals(o.channel());
    }

    /** Dòng ghi vào lịch sử đơn; ký tự điều khiển (Postgres không lưu được \0) và mọi kiểu khoảng trắng gom thành một dấu cách. */
    private static String note(String raw, CinemaPrincipal staff) {
        String reason = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}\\p{Z}]+", " ").strip();
        if (reason.length() < 3 || reason.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Dữ liệu không hợp lệ",
                    Map.of("fields", Map.of("reason", "từ 3 đến 200 ký tự")));
        }
        return (staff.name() == null || staff.name().isBlank() ? "Nhân viên" : staff.name().strip()) + " · " + reason;
    }
}
