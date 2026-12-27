package com.cinema.booking.jobs;

import com.cinema.booking.order.OrderFinalizer;
import com.cinema.booking.payment.GatewayPayment;
import com.cinema.booking.payment.PaymentGateway;
import com.cinema.booking.payment.WebhookService;
import com.cinema.booking.tenant.TenantRef;
import com.cinema.booking.tenant.TenantRefRepository;
import com.cinema.common.db.Sql;
import com.cinema.common.logging.LogFields;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Đối soát đơn chờ thanh toán quá hạn với cổng, và thử hoàn tiền lại cho đơn PAID_NO_SEAT, REFUND_PENDING. */
@Component
public class PaymentReconcileJob {

    public static final Duration GRACE = Duration.ofMinutes(2);
    private static final Set<String> FINISHED = Set.of("SUCCESS", "FAILED", "CANCELLED");
    private static final Logger log = LoggerFactory.getLogger(PaymentReconcileJob.class);

    private record Target(UUID orderId, UUID tenantId, String paymentId, long amount) {
    }

    private final JobsDb jobs;
    private final OrderFinalizer finalizer;
    private final PaymentGateway gateway;
    private final WebhookService webhooks;
    private final TenantRefRepository tenants;
    private final Clock clock;
    private final int batchSize;
    private final Duration budget;

    public PaymentReconcileJob(JobsDb jobs, OrderFinalizer finalizer, PaymentGateway gateway, WebhookService webhooks,
                               TenantRefRepository tenants, Clock clock,
                               @Value("${cinema.jobs.reconcile-batch:200}") int batchSize,
                               @Value("${cinema.jobs.reconcile-budget:30s}") Duration budget) {
        this.jobs = jobs;
        this.finalizer = finalizer;
        this.gateway = gateway;
        this.webhooks = webhooks;
        this.tenants = tenants;
        this.clock = clock;
        this.batchSize = batchSize;
        this.budget = budget;
    }

    @Scheduled(fixedDelayString = "${cinema.jobs.interval:15s}")
    @SchedulerLock(name = "payment-reconcile")
    public void run() {
        // Mỗi lượt có giới hạn số đơn và thời gian để không vượt khóa ShedLock (1 phút); phần còn lại để lượt sau.
        // Lấy ngẫu nhiên: xếp theo đơn cũ nhất thì vài đơn cổng cứ treo hoặc từ chối đứng đầu mãi, đơn của rạp khác không tới lượt.
        long deadline = System.nanoTime() + budget.toNanos();
        var cutoff = Sql.ts(clock.instant().minus(GRACE));
        var overdue = jobs.jdbc().sql("""
                        select o.id, o.tenant_id, o.amount,
                               (select p.provider_payment_id from payment p where p.order_id = o.id order by p.created_at desc limit 1) as pid
                        from orders o where o.status = 'PENDING_PAYMENT' and o.payment_expires_at < ?
                        order by random() limit ?""")
                .params(cutoff, batchSize)
                .query((rs, i) -> new Target(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class), rs.getString("pid"),
                        rs.getLong("amount")))
                .list();
        for (Target t : overdue) {
            if (System.nanoTime() > deadline) {
                return;
            }
            withTenant(t, () -> reconcile(t));
        }
        var unrefunded = jobs.jdbc().sql("""
                        select id, tenant_id from orders where status in ('PAID_NO_SEAT', 'REFUND_PENDING')
                        order by random() limit ?""")
                .param(batchSize)
                .query((rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), null, 0)).list();
        for (Target t : unrefunded) {
            if (System.nanoTime() > deadline) {
                return;
            }
            withTenant(t, () -> webhooks.refund(tenants.get(t.tenantId()), t.orderId()));
        }
    }

    private void reconcile(Target t) {
        TenantRef tenant = tenants.get(t.tenantId());
        GatewayPayment payment = null;
        if (t.paymentId() != null) {
            try {
                payment = gateway.get(tenant.merchantCode(), tenant.merchantSecret(), t.paymentId());
            } catch (RuntimeException e) {
                if (e instanceof ApiException a && "PAYMENT_GATEWAY_REJECTED".equals(a.getCode())) {
                    log.error("Cổng từ chối truy vấn đơn {} (kiểm cấu hình merchant), thử lại sau: {}", t.orderId(), e.getMessage());
                } else {
                    log.warn("Không hỏi được cổng cho đơn {}, thử lại sau: {}", t.orderId(), e.toString());
                }
                return;
            }
        }
        // Webhook mất thì chỗ này là nơi duy nhất ghi kết quả, không thì số thanh toán lỗi thiếu đúng lúc cổng trục trặc.
        if (payment != null && FINISHED.contains(payment.status())) {
            finalizer.recordPayment(payment.paymentId(), payment.status());
        }
        if (payment != null && "SUCCESS".equals(payment.status())) {
            if (finalizer.applyPayment(t.orderId(), "SUCCESS", payment.amount()) == OrderFinalizer.Outcome.NEEDS_REFUND) {
                webhooks.refund(tenant, t.orderId());
            }
        } else {
            finalizer.expire(t.orderId());
        }
    }

    private static void withTenant(Target t, Runnable work) {
        TenantContext.set(t.tenantId());
        LogFields.put(LogFields.ORDER, t.orderId());
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("Đối soát lỗi: {}", e.toString());
        } finally {
            TenantContext.clear();
            LogFields.clear();
        }
    }
}
