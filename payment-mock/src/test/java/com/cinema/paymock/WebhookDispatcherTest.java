package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.paymock.support.PaymockTestBase;
import com.cinema.testsupport.OwnerSql;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;

class WebhookDispatcherTest extends PaymockTestBase {

    private long attemptsOf(String paymentId) {
        return OwnerSql.count("select max(attempt) from paymock.webhook_delivery where payment_id = ?", paymentId);
    }

    @Test
    void failingReceiverIsRetriedWithBackoff() {
        receiver.failTimes(2);
        var p = create();
        simulate(p.text("paymentId"), "success");
        drain();
        assertThat(receiver.received()).isEmpty();
        clock.advance(1, ChronoUnit.SECONDS);
        drain();
        assertThat(receiver.received()).isEmpty();
        clock.advance(4, ChronoUnit.SECONDS);
        drain();
        assertThat(receiver.received()).isEmpty();
        clock.advance(1, ChronoUnit.SECONDS);
        drain();
        assertThat(receiver.received()).hasSize(1);
        assertThat(attemptsOf(p.text("paymentId"))).isEqualTo(3L);
    }

    @Test
    void givesUpAfterSixAttempts() {
        receiver.failTimes(100);
        var p = create();
        simulate(p.text("paymentId"), "success");
        for (int i = 0; i < 8; i++) {
            drain();
            clock.advance(11, ChronoUnit.MINUTES);
        }
        assertThat(OwnerSql.string("select status from paymock.webhook_delivery where payment_id = ?", p.text("paymentId"))).isEqualTo("FAILED");
        assertThat(attemptsOf(p.text("paymentId"))).isEqualTo(6L);
    }

    @Test
    void delayPostponesFirstAttempt() {
        chaos(5000, 0, 0, false, false, false);
        var p = create();
        simulate(p.text("paymentId"), "success");
        drain();
        assertThat(receiver.received()).isEmpty();
        clock.advance(5, ChronoUnit.SECONDS);
        drain();
        assertThat(receiver.received()).hasSize(1);
    }
}
