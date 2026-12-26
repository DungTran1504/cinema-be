package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.crypto.Hmac;
import com.cinema.paymock.support.PaymockTestBase;
import com.cinema.testsupport.OwnerSql;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "paymock.chaos-enabled=false")
class ChaosDisabledTest extends PaymockTestBase {

    private static final String WRONG_PASSWORD = "Basic YWRtaW46c2Fp";

    private HttpResponse<Void> call(String method, String path, String authorization) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json")
                .method(method, method.equals("GET") ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString("{\"failureRatePct\":50}"));
        if (authorization != null) {
            b.header("Authorization", authorization);
        }
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.discarding());
    }

    @Test
    void adminPathsAre404WithoutPasswordPrompt() throws Exception {
        for (String path : List.of("/admin", "/admin/", "/admin/chaos", "/admin/chaos/", "/admin/api/chaos", "/admin/api/payments", "/admin/khong-co",
                "/ADMIN/chaos", "/Admin/api/chaos", "/%61dmin/api/chaos", "/%61%64%6d%69%6e/api/payments", "/admin/%61pi/chaos", "//admin/api/chaos",
                "/admin//api/chaos", "/admin;x=1/api/chaos", "/admin/api/chaos;x=1", "/./admin/api/chaos", "/pay/../admin/api/chaos",
                "/%2561dmin/api/chaos")) {
            for (String method : List.of("GET", "PUT", "PATCH", "POST")) {
                for (String authorization : new String[] {null, admin().get("Authorization"), WRONG_PASSWORD}) {
                    var r = call(method, path, authorization);
                    String what = method + " " + path + " " + (authorization == null ? "không mật khẩu" : authorization.equals(WRONG_PASSWORD) ? "sai" : "đúng");
                    assertThat(r.statusCode()).as(what).isEqualTo(404);
                    assertThat(r.headers().firstValue("WWW-Authenticate")).as(what).isEmpty();
                }
            }
        }
        assertThat(OwnerSql.count("select failure_rate_pct from paymock.chaos_config")).isZero();
    }

    @Test
    void offUnlessAnEnvironmentTurnsItOn() throws Exception {
        var base = new YamlPropertySourceLoader().load("base", new ClassPathResource("application.yml")).get(0);
        assertThat(base.getProperty("paymock.chaos-enabled")).isEqualTo(false);
    }

    @Test
    void disabledChaosIgnoresSavedConfig() {
        chaos(960_000, 100, 3, true, true, true);
        var r = simulate(create().text("paymentId"), "success");
        assertThat(r.text("status")).isEqualTo("SUCCESS");
        drain();
        assertThat(receiver.statuses()).containsExactly("SUCCESS");
        var w = receiver.received().get(0);
        assertThat(Hmac.verify(secret, w.rawBody(), w.signature())).isTrue();
    }

    /** Webhook xếp hàng lúc còn bật (trễ 16 phút, chữ ký sai, bản FAILED giả) rồi mới tắt công tắc. */
    @Test
    void queuedChaosHasNoEffectOnceDisabled() {
        String id = create().text("paymentId");
        simulate(id, "success");
        OwnerSql.update("""
                update paymock.webhook_delivery set signature = 'bad-cu', next_attempt_at = next_attempt_at + interval '16 minutes'
                where payment_id = ?""", id);
        OwnerSql.update("""
                insert into paymock.webhook_delivery (id, payment_id, event_id, payload, signature, next_attempt_at, status, created_at)
                select gen_random_uuid(), payment_id, 'cu', replace(payload, '"SUCCESS"', '"FAILED"'), signature, next_attempt_at + interval '1 second',
                       status, created_at from paymock.webhook_delivery where payment_id = ?""", id);
        drain();
        assertThat(receiver.statuses()).containsExactly("SUCCESS");
        var w = receiver.received().get(0);
        assertThat(Hmac.verify(secret, w.rawBody(), w.signature())).isTrue();
        assertThat(OwnerSql.count("select count(*) from paymock.webhook_delivery where payment_id = ? and status = 'PENDING'", id)).isZero();
    }

    /** Hẹn gửi lại sau khi bên nhận lỗi là chuyện thật, không phải sự cố giả: vẫn phải chờ. */
    @Test
    void retryBackoffStillApplies() {
        receiver.failTimes(1);
        simulate(create().text("paymentId"), "success");
        drain();
        assertThat(receiver.hits()).isEqualTo(1);
        clock.advance(1, ChronoUnit.SECONDS);
        drain();
        assertThat(receiver.statuses()).containsExactly("SUCCESS");
    }

    @Test
    void statsHideChaosUrl() {
        chaos(0, 100, 0, false, false, false);
        var r = http.get("/internal/stats", internal());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("chaosUrl").isNull()).isTrue();
        assertThat(r.body().path("chaosOn").isBoolean()).isTrue();
        assertThat(r.body().path("chaosOn").asBoolean()).isFalse();
    }
}
