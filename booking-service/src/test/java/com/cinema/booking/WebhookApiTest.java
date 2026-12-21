package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WebhookApiTest extends BookingTestBase {

    TenantRef t;
    Opened st;
    TestResponse h;
    TestResponse o;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 10);
        h = holdOnline(t, st, st.seat(1), st.seat(2));
        o = createOrder(t, h);
    }

    private String orderStatus() {
        return getOrder(t, h, o.text("id")).text("status");
    }

    @Test
    void successWebhookSellsSeatsAndIssuesTickets() {
        assertThat(webhook(t, o, "SUCCESS").status()).isEqualTo(200);
        var v = getOrder(t, h, o.text("id"));
        assertThat(v.text("status")).isEqualTo("PAID");
        assertThat(v.body().path("tickets").size()).isEqualTo(2);
        assertThat(v.text("qr")).startsWith("O.");
        assertThat(v.body().path("tickets").get(0).path("qr").asString()).startsWith("T.");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("SOLD");
        assertThat(v.body().path("refundedAt").isNull()).isTrue();
    }

    @Test
    void duplicateWebhookAppliedOnce() {
        String body = webhookBody(t, o, "SUCCESS", 170_000L, UUID.randomUUID().toString());
        sendWebhook(t, body);
        assertThat(sendWebhook(t, body).status()).isEqualTo(200);
        assertThat(OwnerSql.count("select count(*) from ticket where order_id = ?", UUID.fromString(o.text("id")))).isEqualTo(2L);
    }

    @Test
    void failedAfterPaidIsIgnored() {
        webhook(t, o, "SUCCESS");
        webhook(t, o, "FAILED");
        assertThat(orderStatus()).isEqualTo("PAID");
    }

    @Test
    void cancelWithinHoldTimeReturnsSeatsToSameHold() {
        webhook(t, o, "CANCELLED");
        assertThat(orderStatus()).isEqualTo("CANCELLED");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
        var again = createOrder(t, h);
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.text("status")).isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void cancelAfterHoldTimeFreesSeats() {
        clock.advance(11, java.time.temporal.ChronoUnit.MINUTES);
        webhook(t, o, "FAILED");
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
    }

    @Test
    void lateSuccessWithSeatsTakenBecomesRefunded() {
        UUID orderId = UUID.fromString(o.text("id"));
        OwnerSql.update("update orders set status = 'EXPIRED' where id = ?", orderId);
        OwnerSql.update("""
                update seat_inventory set status = 'AVAILABLE', hold_id = null, held_by = null, hold_expires_at = null
                where showtime_id = ? and seat_id in (?, ?)""", st.showtimeId(), st.seat(1), st.seat(2));
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
        webhook(t, o, "SUCCESS");
        assertThat(orderStatus()).isEqualTo("REFUNDED");
        assertThat(gateway.refunds()).contains(o.text("paymentId"));
        assertThat(statusOf(st.showtimeId(), st.seat(2))).isEqualTo("AVAILABLE");
    }

    @Test
    void refundedOrderHasRefundedAt() {
        UUID orderId = UUID.fromString(o.text("id"));
        OwnerSql.update("update orders set status = 'EXPIRED' where id = ?", orderId);
        OwnerSql.update("""
                update seat_inventory set status = 'AVAILABLE', hold_id = null, held_by = null, hold_expires_at = null
                where showtime_id = ? and seat_id in (?, ?)""", st.showtimeId(), st.seat(1), st.seat(2));
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
        webhook(t, o, "SUCCESS");
        var v = getOrder(t, h, o.text("id"));
        assertThat(v.text("status")).isEqualTo("REFUNDED");
        assertThat(java.time.Instant.parse(v.text("refundedAt"))).isEqualTo(clock.instant());
    }

    @Test
    void lateSuccessWithSeatsStillFreeBecomesPaid() {
        UUID orderId = UUID.fromString(o.text("id"));
        OwnerSql.update("update orders set status = 'EXPIRED' where id = ?", orderId);
        OwnerSql.update("""
                update seat_inventory set status = 'AVAILABLE', hold_id = null, held_by = null, hold_expires_at = null
                where showtime_id = ? and seat_id in (?, ?)""", st.showtimeId(), st.seat(1), st.seat(2));
        webhook(t, o, "SUCCESS");
        assertThat(orderStatus()).isEqualTo("PAID");
    }

    @Test
    void amountMismatchDoesNotMarkPaid() {
        sendWebhook(t, webhookBody(t, o, "SUCCESS", 1L, UUID.randomUUID().toString()));
        assertThat(orderStatus()).isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void badSignatureIs400() {
        assertThat(sendWebhook(webhookBody(t, o, "SUCCESS", 170_000L, "e1"), "sai").status()).isEqualTo(400);
        assertThat(orderStatus()).isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void unknownOrderAcknowledged() {
        String body = webhookBody(t, o, "SUCCESS", 170_000L, UUID.randomUUID().toString()).replace(o.text("id"), UUID.randomUUID().toString());
        assertThat(sendWebhook(t, body).status()).isEqualTo(200);
    }

    @Test
    void staleFailedAfterSuccessKeepsPaymentSuccess() {
        webhook(t, o, "SUCCESS");
        webhook(t, o, "FAILED");
        assertThat(OwnerSql.string("select status from payment where order_id = ?", UUID.fromString(o.text("id")))).isEqualTo("SUCCESS");
    }
}
