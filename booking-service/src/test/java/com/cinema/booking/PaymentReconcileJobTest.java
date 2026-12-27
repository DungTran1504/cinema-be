package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.jobs.PaymentReconcileJob;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestResponse;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

class PaymentReconcileJobTest extends BookingTestBase {

    @Autowired
    PaymentReconcileJob reconcileJob;

    TenantRef t;
    Opened st;
    TestResponse h;
    TestResponse o;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 5);
        h = holdOnline(t, st, st.seat(1));
        o = createOrder(t, h);
    }

    private String orderStatus() {
        return OwnerSql.string("select status from orders where id = ?", UUID.fromString(o.text("id")));
    }

    @Test
    void reconcilePaidAtGatewayFinalizesOrder() {
        gateway.setStatus(o.text("paymentId"), "SUCCESS");
        clock.advance(18, ChronoUnit.MINUTES);
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("PAID");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("SOLD");
    }

    @Test
    void reconcileUnpaidExpiresAndFreesSeats() {
        clock.advance(18, ChronoUnit.MINUTES);
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("EXPIRED");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
    }

    private String paymentStatus() {
        return OwnerSql.string("select status from payment where provider_payment_id = ?", o.text("paymentId"));
    }

    /** Trang nền tảng đếm thanh toán lỗi từ bảng payment: webhook mất thì đối soát phải ghi thay. */
    @ParameterizedTest
    @CsvSource({"SUCCESS,PAID", "FAILED,EXPIRED", "CANCELLED,EXPIRED"})
    void lostWebhookResultIsRecordedOnPayment(String atGateway, String order) {
        gateway.setStatus(o.text("paymentId"), atGateway);
        clock.advance(18, ChronoUnit.MINUTES);
        reconcileJob.run();
        assertThat(paymentStatus()).isEqualTo(atGateway);
        assertThat(orderStatus()).isEqualTo(order);
    }

    @Test
    void unpaidPaymentStaysPending() {
        clock.advance(18, ChronoUnit.MINUTES);
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("EXPIRED");
        assertThat(paymentStatus()).isEqualTo("PENDING");
    }

    @Test
    void notReconciledBeforeGrace() {
        clock.advance(16, ChronoUnit.MINUTES);
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void refundDoneButResponseLostIsRecognised() {
        OwnerSql.update("update orders set status = 'PAID_NO_SEAT' where id = ?", UUID.fromString(o.text("id")));
        gateway.loseRefundResponseOnce();
        reconcileJob.run();
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("REFUNDED");
    }

    @Test
    void gatewayAmountMismatchIsNotSold() {
        gateway.setPayment(o.text("paymentId"), "SUCCESS", 1L);
        clock.advance(18, ChronoUnit.MINUTES);
        reconcileJob.run();
        assertThat(orderStatus()).isNotEqualTo("PAID");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isNotEqualTo("SOLD");
    }

    @Test
    void refundRetriedForPaidNoSeat() {
        OwnerSql.update("update orders set status = 'PAID_NO_SEAT' where id = ?", UUID.fromString(o.text("id")));
        gateway.failRefundOnce(o.text("paymentId"));
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("PAID_NO_SEAT");
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("REFUNDED");
    }

    @Autowired
    com.cinema.booking.jobs.JobsDb jobsDb;

    @Autowired
    com.cinema.booking.order.OrderFinalizer finalizer;

    @Autowired
    com.cinema.booking.payment.WebhookService webhooks;

    @Autowired
    com.cinema.booking.tenant.TenantRefRepository tenants;

    @Test
    void runProcessesAtMostBatchSize() {
        createOrder(t, holdOnline(t, st, st.seat(2)));
        createOrder(t, holdOnline(t, st, st.seat(3)));
        clock.advance(18, ChronoUnit.MINUTES);
        var cutoff = com.cinema.common.db.Sql.ts(clock.instant().minus(PaymentReconcileJob.GRACE));
        String overdue = "select count(*) from orders where status = 'PENDING_PAYMENT' and payment_expires_at < ?";
        long before = OwnerSql.count(overdue, cutoff);
        var small = new PaymentReconcileJob(jobsDb, finalizer, gateway, webhooks, tenants, clock, 2, java.time.Duration.ofSeconds(30));
        small.run();
        assertThat(before).isGreaterThanOrEqualTo(3);
        assertThat(before - OwnerSql.count(overdue, cutoff)).isEqualTo(2);
    }

    /** Đơn cổng cứ từ chối đứng đầu hàng mãi thì khách của rạp khác không bao giờ được hoàn. */
    @Test
    void orderGatewayKeepsRejectingDoesNotBlockOtherTenants() {
        gateway.alwaysRejectRefund(o.text("paymentId"));
        String owed = "update orders set status = 'PAID_NO_SEAT', updated_at = ? where id = ?";
        OwnerSql.update(owed, com.cinema.common.db.Sql.ts(clock.instant().minus(2, ChronoUnit.HOURS)), UUID.fromString(o.text("id")));
        TenantRef other = tenant();
        Opened show = openShowtime(other, 3);
        UUID waiting = UUID.fromString(createOrder(other, holdOnline(other, show, show.seat(1))).text("id"));
        OwnerSql.update(owed, com.cinema.common.db.Sql.ts(clock.instant().minus(1, ChronoUnit.HOURS)), waiting);
        var oneAtATime = new PaymentReconcileJob(jobsDb, finalizer, gateway, webhooks, tenants, clock, 1, java.time.Duration.ofSeconds(30));
        String status = "select status from orders where id = ?";
        for (int i = 0; i < 60 && !"REFUNDED".equals(OwnerSql.string(status, waiting)); i++) {
            oneAtATime.run();
        }
        assertThat(OwnerSql.string(status, waiting)).isEqualTo("REFUNDED");
        assertThat(orderStatus()).isEqualTo("PAID_NO_SEAT");
        // Không để lại đơn nợ tiền cho lớp test khác.
        OwnerSql.update("update orders set status = 'REFUNDED' where id = ?", UUID.fromString(o.text("id")));
    }

    @Test
    void lateSuccessSoldSeatCarriesOrderHold() {
        clock.advance(18, ChronoUnit.MINUTES);
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("EXPIRED");
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
        clock.advance(11, ChronoUnit.MINUTES);
        webhook(t, o, "SUCCESS");
        assertThat(orderStatus()).isEqualTo("PAID");
        assertThat(OwnerSql.string("select hold_id::text from seat_inventory where showtime_id = ? and seat_id = ?",
                st.showtimeId(), st.seat(1))).isEqualTo(h.text("holdId"));
    }

    private TestResponse refundByOwner() {
        String owner = com.cinema.testsupport.TestJwt.issue(UUID.randomUUID(), t.id(), java.util.List.of("TENANT_OWNER"), java.util.List.of(), "Lâm Hà");
        return http.post("/api/v1/booking/admin/orders/" + o.text("id") + "/refund", java.util.Map.of("reason", "Khách đổi suất"),
                com.cinema.testsupport.TestHttp.bearer(owner));
    }

    private long refundEvents() {
        return OwnerSql.count("select count(*) from order_event where order_id = ? and status = 'REFUNDED'", UUID.fromString(o.text("id")));
    }

    @Test
    void gatewayDownStaysPendingThenJobFinishes() {
        webhook(t, o, "SUCCESS");
        gateway.down(true);
        var r = refundByOwner();
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        assertThat(r.body().path("order").path("status").asString()).isEqualTo("REFUND_PENDING");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("REFUND_PENDING");
        gateway.down(false);
        reconcileJob.run();
        reconcileJob.run();
        assertThat(orderStatus()).isEqualTo("REFUNDED");
        assertThat(gateway.refunds()).containsOnlyOnce(o.text("paymentId"));
        assertThat(OwnerSql.string("select note from order_event where order_id = ? and status = 'REFUNDED'", UUID.fromString(o.text("id"))))
                .isEqualTo("Đã hoàn tiền qua cổng thanh toán");
        assertThat(refundEvents()).isEqualTo(1);
    }

    /** Job quét đúng lúc request đang gọi cổng: tiền chỉ đi một lần, lịch sử chỉ một dòng đã hoàn. */
    @Test
    void jobDuringStaffRefundMovesMoneyOnce() {
        webhook(t, o, "SUCCESS");
        gateway.duringNextRefund(() -> {
            try {
                Thread.ofVirtual().start(reconcileJob::run).join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        var r = refundByOwner();
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        assertThat(r.body().path("order").path("status").asString()).isEqualTo("REFUNDED");
        assertThat(gateway.refundCalls().stream().filter(o.text("paymentId")::equals)).hasSize(2);
        assertThat(gateway.refunds()).containsOnlyOnce(o.text("paymentId"));
        assertThat(refundEvents()).isEqualTo(1);
    }
}
