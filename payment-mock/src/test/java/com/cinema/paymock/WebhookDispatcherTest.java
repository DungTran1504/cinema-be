package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.crypto.Hmac;
import com.cinema.paymock.support.PaymockTestBase;
import com.cinema.testsupport.OwnerSql;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class WebhookDispatcherTest extends PaymockTestBase {

    private long attemptsOf(String paymentId) {
        return OwnerSql.count("select max(attempt) from paymock.webhook_delivery where payment_id = ?", paymentId);
    }

    private JsonNode tries(String paymentId) {
        return JSON.readTree(OwnerSql.string("select tries from paymock.webhook_delivery where payment_id = ?", paymentId));
    }

    private JsonNode onlyTry(String paymentId) {
        var all = tries(paymentId);
        assertThat(all.size()).isEqualTo(1);
        return all.get(0);
    }

    private String paidId() {
        String id = create().text("paymentId");
        simulate(id, "success");
        return id;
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

    @Test
    void queuedWebhookIsSignedWithCurrentSecret() {
        chaos(5000, 0, 0, false, false, false);
        paidId();
        drain();
        String newSecret = "moi-" + merchant;
        putMerchant("Rạp Mây Xanh", newSecret);
        clock.advance(5, ChronoUnit.SECONDS);
        drain();
        assertThat(receiver.received()).hasSize(1);
        var w = receiver.received().get(0);
        assertThat(Hmac.verify(newSecret, w.rawBody(), w.signature())).isTrue();
        assertThat(Hmac.verify(secret, w.rawBody(), w.signature())).isFalse();
    }

    @Test
    void eachMerchantSignsWithItsOwnSecret() {
        paidId();
        String firstMerchant = merchant;
        String firstSecret = secret;
        merchant = merchant + "B";
        secret = "khac-" + merchant;
        putMerchant("Rạp Hải Đăng", secret);
        paidId();
        drain();
        assertThat(receiver.received()).hasSize(2).allSatisfy(w -> {
            String own = w.json().path("merchantCode").asString().equals(firstMerchant) ? firstSecret : secret;
            assertThat(Hmac.verify(own, w.rawBody(), w.signature())).isTrue();
        });
    }

    @Test
    void retryUsesSecretChangedAfterFirstTry() {
        receiver.reply(400, "{\"code\":\"VALIDATION_FAILED\"}");
        paidId();
        drain();
        String newSecret = "moi-" + merchant;
        putMerchant("Rạp Mây Xanh", newSecret);
        receiver.reply(200, "{\"result\":\"APPLIED\"}");
        clock.advance(1, ChronoUnit.SECONDS);
        drain();
        var signatures = receiver.received();
        assertThat(signatures).hasSize(2);
        assertThat(Hmac.verify(secret, signatures.get(0).rawBody(), signatures.get(0).signature())).isTrue();
        assertThat(Hmac.verify(newSecret, signatures.get(1).rawBody(), signatures.get(1).signature())).isTrue();
    }

    @Test
    void badSignatureStaysBadAfterSecretChange() {
        chaos(5000, 0, 0, false, false, true);
        String id = paidId();
        String newSecret = "moi-" + merchant;
        putMerchant("Rạp Mây Xanh", newSecret);
        clock.advance(5, ChronoUnit.SECONDS);
        drain();
        var w = receiver.received().get(0);
        assertThat(w.signature()).startsWith("bad-")
                .isEqualTo(OwnerSql.string("select signature from paymock.webhook_delivery where payment_id = ?", id));
        assertThat(Hmac.verify(newSecret, w.rawBody(), w.signature())).isFalse();
    }

    @Test
    void everyTryIsRecorded() {
        receiver.failTimes(2);
        receiver.reply(200, "{\"result\":\"APPLIED\"}");
        String id = paidId();
        Instant start = clock.instant();
        drain();
        clock.advance(1, ChronoUnit.SECONDS);
        drain();
        clock.advance(5, ChronoUnit.SECONDS);
        drain();
        var all = tries(id);
        assertThat(all.size()).isEqualTo(3);
        List<Instant> at = new ArrayList<>();
        List<Integer> status = new ArrayList<>();
        all.forEach(t -> at.add(Instant.parse(t.path("at").asString())));
        all.forEach(t -> status.add(t.path("status").asInt()));
        assertThat(at).containsExactly(start, start.plusSeconds(1), start.plusSeconds(6));
        assertThat(status).containsExactly(500, 500, 200);
        assertThat(all.get(0).path("result").isNull()).isTrue();
        assertThat(all.get(2).path("result").asString()).isEqualTo("APPLIED");
    }

    @Test
    void duplicateReplyIsKept() {
        receiver.reply(200, "{\"result\":\"DUPLICATE\"}");
        var t = onlyTry(sentId());
        assertThat(t.path("status").asInt()).isEqualTo(200);
        assertThat(t.path("result").asString()).isEqualTo("DUPLICATE");
    }

    private String sentId() {
        String id = paidId();
        drain();
        return id;
    }

    @Test
    void rejectionCodeIsKeptButNotTheBody() {
        receiver.reply(400, "{\"code\":\"VALIDATION_FAILED\",\"message\":\"chuoi-rieng-cua-ben-nhan\"}");
        String id = sentId();
        var t = onlyTry(id);
        assertThat(t.path("status").asInt()).isEqualTo(400);
        assertThat(t.path("result").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(OwnerSql.string("select d::text from paymock.webhook_delivery d where payment_id = ?", id))
                .doesNotContain("chuoi-rieng-cua-ben-nhan").contains("HTTP 400");
    }

    /** Ký tự \u0000 làm jsonb của Postgres báo lỗi: một bên nhận trả bậy không được kéo cả lượt gửi quay lui. */
    @Test
    void oddResultIsDroppedAndDeliveryStillCounts() {
        for (String odd : List.of("{\"result\":\"A\\u0000B\"}", "{\"result\":\"" + "x".repeat(500) + "\"}", "{\"result\":{\"a\":1}}", "<html>", "[]", "null")) {
            receiver.reply(200, odd);
            String id = sentId();
            var t = onlyTry(id);
            assertThat(t.path("status").asInt()).as(odd).isEqualTo(200);
            assertThat(t.path("result").isNull()).as(odd).isTrue();
        }
    }

    @Test
    void unreachableReceiverIsRecordedWithoutStatus() throws Exception {
        int closedPort;
        try (var s = new ServerSocket(0)) {
            closedPort = s.getLocalPort();
        }
        String id = paidId();
        OwnerSql.update("update paymock.payment set ipn_url = ? where id = ?", "http://localhost:" + closedPort + "/hook", id);
        drain();
        var t = onlyTry(id);
        assertThat(t.path("status").isNull()).isTrue();
        assertThat(t.path("result").asString()).isEqualTo("ConnectException");
    }

    @Test
    void hugeReplyIsCut() {
        receiver.replyForever("{\"result\":\"" + "x".repeat(10_000));
        long start = System.nanoTime();
        String id = sentId();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        // Bộ đệm mạng giữ vài MB; đọc không dừng thì trong một giây đã tới hàng trăm MB.
        assertThat(receiver.bytesSent()).isLessThan(20_000_000);
        assertThat(onlyTry(id).path("status").asInt()).isEqualTo(200);
        assertThat(OwnerSql.count("select length(d::text) from paymock.webhook_delivery d where payment_id = ?", id)).isLessThan(2_000);
    }

    @Test
    void stalledReplyBodyStillCountsAsReceived() {
        receiver.replyThenStall("{\"result\":");
        long start = System.nanoTime();
        String id = sentId();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        assertThat(onlyTry(id).path("status").asInt()).isEqualTo(200);
        assertThat(OwnerSql.string("select status from paymock.webhook_delivery where payment_id = ?", id)).isEqualTo("SENT");
    }

    @Test
    void parallelTicksLoseNoTry() throws Exception {
        chaos(0, 0, 9, false, false, false);
        receiver.failTimes(25);
        List<String> ids = List.of(paidId(), paidId(), paidId());
        try (var pods = Executors.newFixedThreadPool(4)) {
            for (int round = 0; round < 4; round++) {
                Callable<Integer> pod = () -> dispatcher.tick();
                for (var f : pods.invokeAll(List.of(pod, pod, pod, pod))) {
                    f.get();
                }
                drain();
                clock.advance(1, ChronoUnit.MINUTES);
            }
        }
        long recorded = OwnerSql.count("select sum(jsonb_array_length(tries)) from paymock.webhook_delivery where payment_id in (?, ?, ?)", ids.toArray());
        assertThat(OwnerSql.count("select count(*) from paymock.webhook_delivery where status = 'SENT' and payment_id in (?, ?, ?)", ids.toArray()))
                .isEqualTo(30);
        assertThat(recorded).isEqualTo(55).isEqualTo(receiver.hits());
        assertThat(OwnerSql.count("select sum(attempt) from paymock.webhook_delivery where payment_id in (?, ?, ?)", ids.toArray())).isEqualTo(55);
    }
}
