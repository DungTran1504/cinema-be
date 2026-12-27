package com.cinema.booking.order;

import com.cinema.booking.config.BookingProperties;
import com.cinema.booking.hold.HoldOwner;
import com.cinema.booking.hold.HoldService;
import com.cinema.booking.hold.HoldTokens;
import com.cinema.booking.inventory.SeatStatus;
import com.cinema.booking.payment.CreatedPayment;
import com.cinema.booking.payment.PaymentGateway;
import com.cinema.booking.payment.PaymentRequest;
import com.cinema.booking.tenant.TenantRef;
import com.cinema.booking.tenant.TenantRefRepository;
import com.cinema.common.db.Sql;
import com.cinema.common.logging.LogFields;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.tenant.TenantStatus;
import com.cinema.common.text.PhoneNumbers;
import com.cinema.common.web.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {

    public static final Duration PAYMENT_WINDOW = Duration.ofMinutes(15);
    // Lâu hơn timeout gọi cổng (3s kết nối + 5s đọc).
    static final Duration PAY_URL_WAIT = Duration.ofSeconds(9);
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    public record Created(OrderView order, boolean created) {
    }

    private record Reservation(UUID orderId, boolean existing, long amount, String code, int seatCount) {
    }

    private record SeatRow(UUID seatId, String label, long price) {
    }

    private final JdbcClient jdbc;
    private final HoldService holds;
    private final OrderFinalizer finalizer;
    private final OrderViews views;
    private final PaymentGateway gateway;
    private final TenantRefRepository tenants;
    private final ReturnUrlPolicy returnUrls;
    private final BookingProperties props;
    private final Clock clock;
    private final MeterRegistry metrics;
    private final TransactionTemplate tx;

    public OrderService(JdbcClient jdbc, HoldService holds, OrderFinalizer finalizer, OrderViews views, PaymentGateway gateway,
                        TenantRefRepository tenants, ReturnUrlPolicy returnUrls, BookingProperties props, Clock clock,
                        MeterRegistry metrics, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.holds = holds;
        this.finalizer = finalizer;
        this.views = views;
        this.gateway = gateway;
        this.tenants = tenants;
        this.returnUrls = returnUrls;
        this.props = props;
        this.clock = clock;
        this.metrics = metrics;
        this.tx = new TransactionTemplate(txManager);
    }

    /** Tạo đơn online theo 3 bước để không gọi mạng khi đang giữ khóa ghế. */
    public Created createOnline(UUID holdId, String token, CustomerInfo info, String returnUrl) {
        TenantRef tenant = tenants.get(TenantContext.require());
        info.validate();
        returnUrls.check(returnUrl, tenant.slug());
        Reservation r = tx.execute(s -> reserve(s, holdId, token, info, tenant));
        LogFields.put(LogFields.ORDER, r.orderId());
        if (r.existing()) {
            return new Created(awaitPayUrl(r.orderId()), false);
        }
        CreatedPayment payment;
        try {
            // Mã đơn chỉ có sau khi giữ chỗ: FE gửi {orderId} để cổng quay về đúng trang đơn.
            payment = gateway.create(new PaymentRequest(tenant.merchantCode(), tenant.merchantSecret(), r.orderId().toString(), r.amount(),
                    returnUrl.replace("{orderId}", r.orderId().toString()), props.publicBaseUrl() + "/api/v1/booking/payments/webhook",
                    (int) PAYMENT_WINDOW.toSeconds(), r.code(), "Vé xem phim · " + r.seatCount() + " ghế"));
        } catch (RuntimeException e) {
            log.warn("Tạo thanh toán lỗi cho đơn {}: {}", r.orderId(), e.toString());
            tx.executeWithoutResult(s -> finalizer.revertPending(r.orderId(), "Cổng thanh toán không phản hồi"));
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán đang bận, vui lòng thử lại");
        }
        return new Created(tx.execute(s -> {
            jdbc.sql("""
                    insert into payment (id, tenant_id, order_id, provider_payment_id, status, amount, pay_url, created_at)
                    values (?, ?, ?, ?, 'PENDING', ?, ?, ?)""")
                    .params(UUID.randomUUID(), tenant.id(), r.orderId(), payment.paymentId(), r.amount(), payment.payUrl(),
                            Sql.ts(clock.instant()))
                    .update();
            return views.load(r.orderId());
        }), true);
    }

    /** Request song song cho cùng lượt giữ: chờ request đầu tạo xong thanh toán. */
    private OrderView awaitPayUrl(UUID orderId) {
        long deadline = System.nanoTime() + PAY_URL_WAIT.toNanos();
        while (true) {
            OrderView v = tx.execute(s -> views.load(orderId));
            if (v.payUrl() != null) {
                return v;
            }
            if (!OrderStatus.PENDING_PAYMENT.name().equals(v.status())) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán đang bận, vui lòng thử lại");
            }
            if (System.nanoTime() > deadline) {
                throw paymentPending();
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw paymentPending();
            }
        }
    }

    private static ApiException paymentPending() {
        return new ApiException(HttpStatus.CONFLICT, "ORDER_PAYMENT_PENDING", "Đơn đang tạo thanh toán, vui lòng thử lại sau giây lát");
    }

    public OrderView get(UUID orderId, String token) {
        TenantContext.require();
        return tx.execute(s -> {
            checkToken(orderId, token);
            return views.load(orderId);
        });
    }

    private void checkToken(UUID orderId, String token) {
        UUID holdId = jdbc.sql("select hold_id from orders where id = ?").param(orderId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy đơn"));
        String hash = jdbc.sql("select token_hash from hold where id = ?").param(holdId).query(String.class).optional().orElse(null);
        if (hash == null || token == null || !hash.equals(HoldTokens.hash(token))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "HOLD_FORBIDDEN", "Đơn không thuộc về bạn");
        }
    }

    /** Khách hủy đơn chờ trả để đổi ghế: hủy ở cổng trước, rồi mới trả ghế (không gọi mạng khi giữ khoá). */
    public OrderView cancelOnline(UUID orderId, String token) {
        TenantRef tenant = tenants.get(TenantContext.require());
        String paymentId = tx.execute(s -> {
            checkToken(orderId, token);
            String status = jdbc.sql("select status from orders where id = ?").param(orderId).query(String.class).single();
            if (!OrderStatus.PENDING_PAYMENT.name().equals(status)) {
                throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_PENDING", "Đơn không còn chờ thanh toán");
            }
            return jdbc.sql("select provider_payment_id from payment where order_id = ?").param(orderId).query(String.class).optional()
                    .orElseThrow(OrderService::paymentPending);
        });
        String gatewayStatus;
        try {
            gatewayStatus = gateway.cancel(tenant.merchantCode(), tenant.merchantSecret(), paymentId);
        } catch (RuntimeException e) {
            log.warn("Hủy thanh toán lỗi cho đơn {}: {}", orderId, e.toString());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán đang bận, vui lòng thử lại");
        }
        if ("SUCCESS".equals(gatewayStatus)) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_ALREADY_PAID", "Đơn đã được thanh toán");
        }
        finalizer.cancelByCustomer(orderId);
        return tx.execute(s -> views.load(orderId));
    }

    private Reservation reserve(org.springframework.transaction.TransactionStatus status, UUID holdId, String token, CustomerInfo info,
                                TenantRef tenant) {
        HoldService.HoldRow h = holds.verified(holdId, new HoldOwner.Online(token));
        var locked = finalizer.lockSale(h.showtimeId());
        jdbc.sql("select id from hold where id = ? for update").param(holdId).query(UUID.class).single();
        Optional<UUID> existing = jdbc.sql("select id from orders where hold_id = ? and status = 'PENDING_PAYMENT'").param(holdId)
                .query(UUID.class).optional();
        if (existing.isPresent()) {
            status.setRollbackOnly();
            return new Reservation(existing.get(), true, 0, null, 0);
        }
        if (tenant.status() == TenantStatus.LOCKED || !tenant.onlineSalesEnabled()) {
            throw HoldService.onlineSalesPaused();
        }
        if (!"ON_SALE".equals(locked.salesStatus()) || !locked.onlineSales()) {
            throw OrderFinalizer.salesClosed();
        }
        Instant now = clock.instant();
        h = holds.verified(holdId, new HoldOwner.Online(token));
        if (!h.status().equals("ACTIVE") || !h.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.GONE, "HOLD_EXPIRED", "Lượt giữ ghế đã hết hạn");
        }
        List<SeatRow> seats = jdbc.sql("select seat_id, seat_label, price from seat_inventory where hold_id = ? and status = 'HELD' order by seat_label")
                .param(holdId).query((rs, i) -> new SeatRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3))).list();
        if (seats.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Chưa chọn ghế", Map.of("fields", Map.of("seatIds", "bắt buộc")));
        }
        UUID tenantId = TenantContext.require();
        UUID orderId = UUID.randomUUID();
        long amount = seats.stream().mapToLong(SeatRow::price).sum();
        UUID cinemaId = jdbc.sql("select cinema_id from showtime_state where showtime_id = ?").param(h.showtimeId()).query(UUID.class).single();
        Instant payExpires = now.plus(PAYMENT_WINDOW);
        String code = uniqueCode(tenantId);
        jdbc.sql("""
                insert into orders (id, tenant_id, code, showtime_id, cinema_id, hold_id, channel, status, amount, customer_name, phone,
                                    phone_normalized, email, payment_method, payment_expires_at, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, 'ONLINE', 'PENDING_PAYMENT', ?, ?, ?, ?, ?, 'ONLINE', ?, ?, ?)""")
                .params(orderId, tenantId, code, h.showtimeId(), cinemaId, holdId, amount, info.customerName(), info.phone(),
                        PhoneNumbers.normalize(info.phone()), info.email(), Sql.ts(payExpires), Sql.ts(now), Sql.ts(now))
                .update();
        insertOrderSeats(tenantId, orderId, seats);
        jdbc.sql("update seat_inventory set status = 'PENDING_PAYMENT', hold_expires_at = ?, updated_at = ? where hold_id = ? and status = 'HELD'")
                .params(Sql.ts(payExpires), Sql.ts(now), holdId).update();
        jdbc.sql("update hold set status = 'CONVERTED' where id = ?").param(holdId).update();
        jdbc.sql("insert into order_event (id, tenant_id, order_id, status, note, at) values (?, ?, ?, 'PENDING_PAYMENT', ?, ?)")
                .params(UUID.randomUUID(), tenantId, orderId, "Tạo đơn, chờ thanh toán", Sql.ts(now)).update();
        finalizer.publish(h.showtimeId(), seats.stream().map(SeatRow::seatId).toList(), SeatStatus.PENDING_PAYMENT,
                com.cinema.booking.inventory.HeldBy.ONLINE);
        metrics.counter("booking.orders", "status", "PENDING_PAYMENT").increment();
        return new Reservation(orderId, false, amount, code, seats.size());
    }

    void insertOrderSeats(UUID tenantId, UUID orderId, List<SeatRow> seats) {
        for (SeatRow s : seats) {
            jdbc.sql("insert into order_seat (tenant_id, order_id, seat_id, seat_label, price) values (?, ?, ?, ?, ?)")
                    .params(tenantId, orderId, s.seatId(), s.label(), s.price()).update();
        }
    }

    public String uniqueCode(UUID tenantId) {
        for (int i = 0; i < 5; i++) {
            String code = OrderCodes.next();
            if (jdbc.sql("select count(*) from orders where code = ?").param(code).query(Long.class).single() == 0) {
                return code;
            }
        }
        throw new IllegalStateException("không sinh được mã đơn");
    }
}
