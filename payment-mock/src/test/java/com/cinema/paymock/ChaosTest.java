package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.crypto.Hmac;
import com.cinema.paymock.support.PaymockTestBase;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChaosTest extends PaymockTestBase {

    @Test
    void duplicatesShareEventId() {
        chaos(0, 0, 2, false, false, false);
        simulate(create().text("paymentId"), "success");
        drain();
        assertThat(receiver.eventIds()).hasSize(3).containsOnly(receiver.eventIds().get(0));
    }

    @Test
    void dropMeansNoDelivery() {
        chaos(0, 0, 0, true, false, false);
        var p = create();
        simulate(p.text("paymentId"), "success");
        drain();
        assertThat(receiver.received()).isEmpty();
        assertThat(http.get("/api/payments/" + p.text("paymentId"), signed(p.text("paymentId"))).text("status")).isEqualTo("SUCCESS");
    }

    @Test
    void outOfOrderSendsStaleFailedAfterSuccess() {
        chaos(0, 0, 0, false, true, false);
        simulate(create().text("paymentId"), "success");
        drain();
        clock.advance(2, ChronoUnit.SECONDS);
        drain();
        assertThat(receiver.statuses()).containsExactly("SUCCESS", "FAILED");
        var stale = receiver.received().get(1).json().path("occurredAt").asString();
        var fresh = receiver.received().get(0).json().path("occurredAt").asString();
        assertThat(java.time.Instant.parse(stale)).isBefore(java.time.Instant.parse(fresh));
    }

    @Test
    void badSignatureSendsInvalidSignature() {
        chaos(0, 0, 0, false, false, true);
        simulate(create().text("paymentId"), "success");
        drain();
        var w = receiver.received().get(0);
        assertThat(Hmac.verify(secret, w.rawBody(), w.signature())).isFalse();
    }

    @Test
    void fullFailureRateTurnsSuccessIntoFailed() {
        chaos(0, 100, 0, false, false, false);
        var r = simulate(create().text("paymentId"), "success");
        assertThat(r.text("status")).isEqualTo("FAILED");
    }

    @Test
    void chaosApiRequiresBasicAuth() {
        assertThat(http.get("/admin/api/chaos", Map.of()).status()).isEqualTo(401);
        assertThat(http.get("/admin/api/chaos", admin()).status()).isEqualTo(200);
    }
}
