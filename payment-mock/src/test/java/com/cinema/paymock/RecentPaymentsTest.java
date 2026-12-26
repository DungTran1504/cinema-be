package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.paymock.support.PaymockTestBase;
import com.cinema.testsupport.OwnerSql;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class RecentPaymentsTest extends PaymockTestBase {

    @BeforeEach
    void noOldPayments() {
        OwnerSql.update("delete from paymock.webhook_delivery");
        OwnerSql.update("delete from paymock.payment");
    }

    private JsonNode recent() {
        var r = http.get("/admin/api/payments", admin());
        assertThat(r.status()).isEqualTo(200);
        return r.body();
    }

    @Test
    void newestFirstAtMostTwenty() {
        List<String> created = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            created.add(create().text("paymentId"));
            clock.advance(1, ChronoUnit.SECONDS);
        }
        List<String> shown = new ArrayList<>();
        recent().forEach(p -> shown.add(p.path("id").asString()));
        assertThat(shown).isEqualTo(created.subList(1, 21).reversed());
    }

    @Test
    void unpaidPaymentHasNoFinishedAt() {
        Instant now = clock.instant();
        String id = create(createBody(190_000, "MX-7K3Q9P", null)).text("paymentId");
        var p = recent().get(0);
        assertThat(p.path("id").asString()).isEqualTo(id);
        assertThat(Instant.parse(p.path("createdAt").asString())).isEqualTo(now);
        assertThat(p.path("finishedAt").isNull()).isTrue();
        assertThat(p.path("merchantName").asString()).isEqualTo("Rạp Mây Xanh");
        assertThat(p.path("orderCode").asString()).isEqualTo("MX-7K3Q9P");
        assertThat(p.path("amount").asLong()).isEqualTo(190_000);
        assertThat(p.path("status").asString()).isEqualTo("PENDING");
        assertThat(p.path("deliveries").isArray()).isTrue();
        assertThat(p.path("deliveries").size()).isZero();
        assertThat(p.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrder("id", "createdAt", "finishedAt", "merchantName",
                "orderCode", "amount", "status", "deliveries");
    }

    @Test
    void eachPaymentHasItsOwnTries() {
        receiver.failTimes(1);
        receiver.reply(200, "{\"result\":\"APPLIED\"}");
        String first = create().text("paymentId");
        simulate(first, "success");
        Instant paid = clock.instant();
        drain();
        clock.advance(1, ChronoUnit.SECONDS);
        drain();
        chaos(0, 0, 0, false, false, true);
        simulate(create().text("paymentId"), "success");
        var both = recent();
        var signedBadly = both.get(0).path("deliveries");
        assertThat(signedBadly.size()).isEqualTo(1);
        assertThat(signedBadly.get(0).path("badSignature").asBoolean()).isTrue();
        assertThat(signedBadly.get(0).path("status").asString()).isEqualTo("PENDING");
        assertThat(Instant.parse(signedBadly.get(0).path("nextAttemptAt").asString())).isEqualTo(clock.instant());
        assertThat(signedBadly.get(0).path("tries").size()).isZero();

        var p = both.get(1);
        assertThat(p.path("id").asString()).isEqualTo(first);
        assertThat(Instant.parse(p.path("finishedAt").asString())).isEqualTo(paid);
        var d = p.path("deliveries").get(0);
        assertThat(d.path("badSignature").asBoolean()).isFalse();
        assertThat(d.path("status").asString()).isEqualTo("SENT");
        assertThat(d.path("tries").size()).isEqualTo(2);
        assertThat(d.path("tries").get(0).path("status").asInt()).isEqualTo(500);
        assertThat(Instant.parse(d.path("tries").get(1).path("at").asString())).isEqualTo(paid.plusSeconds(1));
        assertThat(d.path("tries").get(1).path("result").asString()).isEqualTo("APPLIED");
    }

    @Test
    void droppedWebhookIsListedWithoutTries() {
        chaos(0, 0, 0, true, false, false);
        simulate(create().text("paymentId"), "success");
        drain();
        var d = recent().get(0).path("deliveries");
        assertThat(d.size()).isEqualTo(1);
        assertThat(d.get(0).path("status").asString()).isEqualTo("DROPPED");
        assertThat(d.get(0).path("tries").size()).isZero();
    }

    /** Hoàn tiền sửa updated_at; giờ khách trả xong thì không đổi. */
    @Test
    void refundKeepsFinishedAt() {
        String id = create().text("paymentId");
        simulate(id, "success");
        Instant paid = clock.instant();
        clock.advance(3, ChronoUnit.MINUTES);
        http.post("/api/payments/" + id + "/refund", null, signed(id));
        var p = recent().get(0);
        assertThat(p.path("status").asString()).isEqualTo("REFUNDED");
        assertThat(Instant.parse(p.path("finishedAt").asString())).isEqualTo(paid);
    }

    private void delivery(String paymentId, String status, String age) {
        OwnerSql.update("""
                insert into paymock.webhook_delivery (id, payment_id, event_id, payload, signature, next_attempt_at, status, created_at)
                values (gen_random_uuid(), ?, 'e', '{}', 's', now(), ?, ?::timestamptz - ?::interval)""", paymentId, status, clock.instant().toString(), age);
    }

    @Test
    void webhookRatePerMerchant() {
        String mine = create().text("paymentId");
        String myMerchant = merchant;
        delivery(mine, "SENT", "1 minute");
        delivery(mine, "SENT", "23 hours");
        delivery(mine, "FAILED", "2 hours");
        delivery(mine, "DROPPED", "3 hours");
        delivery(mine, "PENDING", "1 minute");
        delivery(mine, "SENT", "25 hours");
        setUpOtherMerchant();
        delivery(create().text("paymentId"), "DROPPED", "1 minute");

        var webhooks = http.get("/internal/stats", internal()).body().path("webhooks");
        assertThat(webhooks.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrder(myMerchant, merchant);
        assertThat(webhooks.path(myMerchant).toString()).isEqualTo("{\"sent\":2,\"total\":4}");
        assertThat(webhooks.path(merchant).toString()).isEqualTo("{\"sent\":0,\"total\":1}");
    }

    private void setUpOtherMerchant() {
        merchant = merchant + "B";
        putMerchant("Rạp Hải Đăng", secret);
    }

    @Test
    void statsTellWhetherChaosIsOn() {
        var off = http.get("/internal/stats", internal()).body();
        assertThat(off.path("chaosUrl").asString()).isEqualTo("http://localhost:18084/admin/chaos");
        assertThat(off.path("chaosOn").isBoolean()).isTrue();
        assertThat(off.path("chaosOn").asBoolean()).isFalse();
        chaos(0, 5, 0, false, false, false);
        assertThat(http.get("/internal/stats", internal()).body().path("chaosOn").asBoolean()).isTrue();
    }

    @Test
    void statsRequireInternalToken() {
        assertThat(http.get("/internal/stats", Map.of()).status()).isEqualTo(401);
        assertThat(http.get("/internal/stats", admin()).status()).isEqualTo(401);
        assertThat(http.get("/internal/stats", internal()).status()).isEqualTo(200);
    }
}
