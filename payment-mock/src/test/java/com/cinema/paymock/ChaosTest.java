package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.crypto.Hmac;
import com.cinema.paymock.support.PaymockTestBase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;
import tools.jackson.databind.node.ObjectNode;

class ChaosTest extends PaymockTestBase {

    @Autowired
    private ITemplateEngine templates;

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
        assertThat(http.patch("/admin/api/chaos", Map.of("failureRatePct", 50), Map.of()).status()).isEqualTo(401);
        assertThat(http.get("/admin/api/chaos", admin()).body().path("failureRatePct").asInt()).isZero();
        assertThat(http.get("/admin/api/payments", Map.of()).status()).isEqualTo(401);
        assertThat(http.get("/admin/api/payments", admin()).status()).isEqualTo(200);
    }

    /** Thân đúng như experiments/lib/chaos.sh gửi. */
    @Test
    void putReplacesWholeConfig() {
        chaos(7, 7, 7, true, true, true);
        String body = "{\"webhookDelayMs\":960000,\"failureRatePct\":0,\"duplicateCount\":3,\"dropWebhook\":false,\"outOfOrder\":false,\"badSignature\":false}";
        var r = http.put("/admin/api/chaos", body, admin());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).isEqualTo(JSON.readTree(body));
        assertThat(http.get("/admin/api/chaos", admin()).body()).isEqualTo(JSON.readTree(body));
    }

    @Test
    void patchChangesOnlyGivenKnob() {
        chaos(1500, 20, 2, true, true, true);
        ObjectNode expected = (ObjectNode) http.get("/admin/api/chaos", admin()).body();
        ObjectNode changes = JSON.createObjectNode().put("webhookDelayMs", 0L).put("failureRatePct", 35).put("duplicateCount", 4)
                .put("dropWebhook", false).put("outOfOrder", false).put("badSignature", false);
        for (var knob : changes.properties()) {
            expected.set(knob.getKey(), knob.getValue());
            var r = http.patch("/admin/api/chaos", Map.of(knob.getKey(), knob.getValue()), admin());
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.body().toString()).as(knob.getKey()).isEqualTo(expected.toString());
        }
        assertThat(http.patch("/admin/api/chaos", "{}", admin()).body().toString()).isEqualTo(expected.toString());
    }

    @Test
    void patchRejectsOutOfRange() {
        chaos(1500, 20, 2, false, false, false);
        for (String body : List.of("{\"webhookDelayMs\":-1}", "{\"failureRatePct\":101}", "{\"failureRatePct\":-5}", "{\"duplicateCount\":11}",
                "{\"duplicateCount\":-1}", "{\"failureRatePct\":\"nhiều\"}", "{\"failureRatePct\":50,\"duplicateCount\":99}")) {
            var r = http.patch("/admin/api/chaos", body, admin());
            assertThat(r.status()).as(body).isEqualTo(400);
            assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
        }
        assertThat(http.get("/admin/api/chaos", admin()).body().path("failureRatePct").asInt()).isEqualTo(20);
        assertThat(http.get("/admin/api/chaos", admin()).body().path("duplicateCount").asInt()).isEqualTo(2);
    }

    /** Số cực lớn thì giờ hẹn gửi không lưu được và mọi lần trả tiền lỗi. Pha trễ 16 phút của E7 vẫn được. */
    @Test
    void delayIsCappedAtOneDay() {
        String full = "{\"webhookDelayMs\":%d,\"failureRatePct\":0,\"duplicateCount\":0,\"dropWebhook\":false,\"outOfOrder\":false,\"badSignature\":false}";
        chaos(1500, 0, 0, false, false, false);
        for (long tooLong : new long[] {86_400_001L, Long.MAX_VALUE}) {
            for (var r : List.of(http.put("/admin/api/chaos", full.formatted(tooLong), admin()),
                    http.patch("/admin/api/chaos", Map.of("webhookDelayMs", tooLong), admin()))) {
                assertThat(r.status()).as(tooLong + " ms").isEqualTo(400);
                assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
            }
        }
        assertThat(http.get("/admin/api/chaos", admin()).body().path("webhookDelayMs").asLong()).isEqualTo(1500);
        for (long allowed : new long[] {960_000L, 86_400_000L}) {
            assertThat(http.put("/admin/api/chaos", full.formatted(allowed), admin()).status()).isEqualTo(200);
            assertThat(http.patch("/admin/api/chaos", Map.of("webhookDelayMs", allowed), admin()).body().path("webhookDelayMs").asLong()).isEqualTo(allowed);
        }
        assertThat(simulate(create().text("paymentId"), "success").text("status")).isEqualTo("SUCCESS");
    }

    @Test
    void chaosPageFollowsDesign() {
        String page = http.get("/admin/chaos", admin()).body().asString();
        assertThat(page).contains("Độ trễ webhook", "Tỉ lệ thất bại", "Số lần gửi trùng", "Mất webhook", "Gửi sai thứ tự", "Sai chữ ký");
        assertThat(page).contains("mã 400").doesNotContain("mã 401");
        assertThat(page).contains("Về quản trị nền tảng", "href=\"http://localhost:4202\"", ">localhost:18084<");
        assertThat(page).contains("src=\"/assets/chaos.js\"", "href=\"/assets/admin.css\"", "href=\"/assets/platform.css\"");
        assertThat(page).as("không script nội tuyến").doesNotContainPattern("<script(?![^>]*\\ssrc=)").doesNotContainPattern("\\son[a-z]+=");
        for (String asset : List.of("chaos.js", "admin.css", "platform.css")) {
            var r = http.get("/assets/" + asset, Map.of());
            assertThat(r.status()).as(asset).isEqualTo(200);
            assertThat(String.valueOf(r.headers().getContentType())).as(asset).startsWith(asset.endsWith(".js") ? "text/javascript" : "text/css");
        }
    }

    @Test
    void chaosPageHidesPlatformLinkWhenBlank() {
        for (String blank : new String[] {"", " ", null}) {
            var model = new Context(Locale.of("vi"), new HashMap<>(Map.of("host", "pay.rap.vn")));
            model.setVariable("platformUrl", blank);
            assertThat(templates.process("chaos", model)).contains("pay.rap.vn", "Nút vặn sự cố").doesNotContain("Về quản trị nền tảng");
        }
    }

    @Test
    void parallelPatchesKeepEachOther() throws Exception {
        try (var people = Executors.newFixedThreadPool(2)) {
            for (int i = 1; i <= 40; i++) {
                int n = i;
                Callable<Integer> delay = () -> http.patch("/admin/api/chaos", Map.of("webhookDelayMs", n), admin()).status();
                Callable<Integer> failure = () -> http.patch("/admin/api/chaos", Map.of("failureRatePct", n), admin()).status();
                for (var f : people.invokeAll(List.of(delay, failure))) {
                    assertThat(f.get()).isEqualTo(200);
                }
                var now = http.get("/admin/api/chaos", admin()).body();
                assertThat(List.of(now.path("webhookDelayMs").asInt(), now.path("failureRatePct").asInt())).containsExactly(n, n);
            }
        }
    }

    private int send(String method, String path, String contentType, String body) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).method(method, HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", contentType).header("Authorization", admin().get("Authorization"));
        return HttpClient.newHttpClient().send(req.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void formPostIsGone() throws Exception {
        String form = "webhookDelayMs=0&failureRatePct=77&duplicateCount=0&dropWebhook=true&outOfOrder=false&badSignature=false";
        assertThat(send("POST", "/admin/chaos", "application/x-www-form-urlencoded", form)).isEqualTo(405);
        assertThat(send("POST", "/admin/api/chaos", "application/x-www-form-urlencoded", "_method=PUT&" + form)).isEqualTo(405);
        assertThat(http.get("/admin/api/chaos", admin()).body().path("failureRatePct").asInt()).isZero();
    }

    /** Trang khác chỉ gửi được các kiểu nội dung này mà không bị trình duyệt hỏi trước. */
    @Test
    void writesAcceptOnlyJson() throws Exception {
        for (String method : List.of("PUT", "PATCH")) {
            for (String type : List.of("text/plain", "application/x-www-form-urlencoded", "multipart/form-data; boundary=x")) {
                assertThat(send(method, "/admin/api/chaos", type, "{\"failureRatePct\":77}")).as(method + " " + type).isEqualTo(415);
            }
        }
        assertThat(http.get("/admin/api/chaos", admin()).body().path("failureRatePct").asInt()).isZero();
    }
}
