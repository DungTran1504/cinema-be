package com.cinema.booking.payment;

import com.cinema.booking.order.OrderFinalizer;
import com.cinema.booking.tenant.TenantRef;
import com.cinema.booking.tenant.TenantRefRepository;
import com.cinema.common.crypto.Hmac;
import com.cinema.common.db.Sql;
import com.cinema.common.logging.LogFields;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final JdbcClient jdbc;
    private final TenantRefRepository tenants;
    private final OrderFinalizer finalizer;
    private final PaymentGateway gateway;
    private final JsonMapper json;
    private final Clock clock;
    private final MeterRegistry metrics;
    private final TransactionTemplate tx;

    public WebhookService(JdbcClient jdbc, TenantRefRepository tenants, OrderFinalizer finalizer, PaymentGateway gateway, JsonMapper json,
                          Clock clock, MeterRegistry metrics, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.tenants = tenants;
        this.finalizer = finalizer;
        this.gateway = gateway;
        this.json = json;
        this.clock = clock;
        this.metrics = metrics;
        this.tx = new TransactionTemplate(txManager);
    }

    public String handle(String rawBody, String signature) {
        WebhookPayload p;
        try {
            p = json.readValue(rawBody, WebhookPayload.class);
        } catch (RuntimeException e) {
            throw badRequest();
        }
        TenantRef tenant = tenants.byMerchantCode(p.merchantCode()).orElseThrow(this::badSignature);
        if (!Hmac.verify(tenant.merchantSecret(), rawBody, signature)) {
            throw badSignature();
        }
        TenantContext.set(tenant.id());
        LogFields.put(LogFields.ORDER, p.orderRef());
        try {
            String result = tx.execute(s -> process(p));
            count(result);
            if (OrderFinalizer.Outcome.NEEDS_REFUND.name().equals(result)) {
                refund(tenant, UUID.fromString(p.orderRef()));
            }
            return result;
        } finally {
            TenantContext.clear();
            LogFields.clear();
        }
    }

    /** Hoàn tiền đơn PAID_NO_SEAT, REFUND_PENDING; lỗi thì giữ nguyên để job đối soát thử lại. Cần TenantContext, gọi ngoài giao dịch. */
    public boolean refund(TenantRef tenant, UUID orderId) {
        String paymentId = tx.execute(s -> jdbc.sql("select provider_payment_id from payment where order_id = ? order by created_at desc limit 1")
                .param(orderId).query(String.class).optional().orElse(null));
        if (paymentId == null) {
            log.warn("Đơn {} không có mã giao dịch ở cổng, không tự hoàn tiền được", orderId);
            return false;
        }
        try {
            gateway.refund(tenant.merchantCode(), tenant.merchantSecret(), paymentId);
        } catch (RuntimeException e) {
            // Lần hoàn trước có thể đã xong nhưng mất phản hồi: hỏi lại cổng trước khi coi là lỗi.
            if (!refundedAtGateway(tenant, paymentId)) {
                log.warn("Hoàn tiền đơn {} lỗi, sẽ thử lại: {}", orderId, e.toString());
                return false;
            }
        }
        tx.executeWithoutResult(s -> finalizer.markRefunded(orderId));
        return true;
    }

    private boolean refundedAtGateway(TenantRef tenant, String paymentId) {
        try {
            return "REFUNDED".equals(gateway.get(tenant.merchantCode(), tenant.merchantSecret(), paymentId).status());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private String process(WebhookPayload p) {
        int inserted = jdbc.sql("insert into payment_event (event_id, tenant_id, received_at) values (?, ?, ?) on conflict (event_id) do nothing")
                .params(p.eventId(), TenantContext.require(), Sql.ts(clock.instant())).update();
        if (inserted == 0) {
            return "DUPLICATE";
        }
        UUID orderId;
        try {
            orderId = UUID.fromString(p.orderRef());
        } catch (IllegalArgumentException e) {
            return OrderFinalizer.Outcome.UNKNOWN_ORDER.name();
        }
        String result = finalizer.applyPayment(orderId, p.status(), p.amount()).name();
        // Sự kiện cũ (FAILED tới sau SUCCESS) không ghi đè; chỉ SUCCESS được thay FAILED/CANCELLED.
        jdbc.sql("""
                        update payment set status = ? where provider_payment_id = ?
                          and (status = 'PENDING' or (? = 'SUCCESS' and status in ('FAILED', 'CANCELLED')))""")
                .params(p.status(), p.paymentId(), p.status()).update();
        jdbc.sql("update payment_event set result = ? where event_id = ?").params(result, p.eventId()).update();
        return result;
    }

    private void count(String result) {
        metrics.counter("booking.webhooks", "result", result.toLowerCase()).increment();
    }

    private ApiException badSignature() {
        count("BAD_SIGNATURE");
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Chữ ký webhook không hợp lệ");
    }

    private static ApiException badRequest() {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Webhook không đọc được");
    }
}
