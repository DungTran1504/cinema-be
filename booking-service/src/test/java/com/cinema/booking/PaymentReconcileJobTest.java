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
        gateway.failRefundOnce();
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
}
