package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.crypto.Hmac;
import com.cinema.paymock.support.PaymockTestBase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PaymentFlowTest extends PaymockTestBase {

    @Test
    void createRequiresValidSignature() {
        assertThat(http.post("/api/payments", createBody(1000), Map.of("X-Signature", "sai")).status()).isEqualTo(401);
    }

    @Test
    void createReturnsPayUrl() {
        var p = create();
        assertThat(p.status()).isEqualTo(201);
        assertThat(p.text("payUrl")).isEqualTo("http://localhost:18084/pay/" + p.text("paymentId"));
        assertThat(http.get("/api/payments/" + p.text("paymentId"), signed(p.text("paymentId"))).text("status")).isEqualTo("PENDING");
    }

    @Test
    void successSendsSignedWebhook() {
        var p = create();
        simulate(p.text("paymentId"), "success");
        drain();
        assertThat(receiver.received()).hasSize(1);
        var w = receiver.received().get(0);
        assertThat(w.json().path("status").asString()).isEqualTo("SUCCESS");
        assertThat(w.json().path("amount").asLong()).isEqualTo(170_000L);
        assertThat(w.json().path("merchantCode").asString()).isEqualTo(merchant);
        assertThat(Hmac.verify(secret, w.rawBody(), w.signature())).isTrue();
    }

    @Test
    void completingTwiceIsIdempotent() {
        var p = create();
        simulate(p.text("paymentId"), "success");
        simulate(p.text("paymentId"), "fail");
        drain();
        assertThat(receiver.statuses()).containsExactly("SUCCESS");
    }

    @Test
    void returnRedirectCarriesStatus() throws Exception {
        var p = create();
        var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        var res = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/pay/" + p.text("paymentId") + "/cancel"))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(res.statusCode()).isEqualTo(303);
        assertThat(res.headers().firstValue("Location").orElseThrow()).startsWith("http://rap.localhost:4200/orders/x?")
                .contains("status=CANCELLED").contains("paymentId=" + p.text("paymentId"));
    }

    private String page(String paymentId) throws Exception {
        var res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/pay/" + paymentId)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(200);
        return res.body();
    }

    @Test
    void payPageFollowsGatewayDesign() throws Exception {
        var p = create(createBody(190_000, "MX-7K3Q9P", "Vé xem phim · 2 ghế"));
        assertThat(page(p.text("paymentId"))).contains("Môi trường thử nghiệm — không trừ tiền thật", "«Tên nền tảng» Pay", "Thanh toán cho",
                "Rạp Mây Xanh", "190.000 ₫", "MX-7K3Q9P", "Vé xem phim · 2 ghế", "Giao dịch hết hạn sau", "Thanh toán thành công",
                "Thanh toán thất bại", "Hủy và quay về rạp", "/assets/tokens.css");
    }

    @Test
    void payPageWithoutCodeShowsOrderRef() throws Exception {
        String body = createBody(170_000);
        var p = create(body);
        assertThat(page(p.text("paymentId"))).contains(JSON.readTree(body).path("orderRef").asString()).doesNotContain("Nội dung");
    }

    @Test
    void endedPaymentShowsResultAndReturnLink() throws Exception {
        var p = create();
        var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/pay/" + p.text("paymentId") + "/cancel"))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(page(p.text("paymentId"))).contains("Giao dịch đã hủy", "Quay về trang của rạp", "status=CANCELLED")
                .doesNotContain("Thanh toán thành công");
    }

    @Test
    void displayFieldsTooLongRejected() {
        var r = create(createBody(170_000, "M".repeat(33), null));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(create(createBody(170_000, null, "x".repeat(201))).status()).isEqualTo(400);
    }

    @Test
    void staticAssetsServed() throws Exception {
        var css = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/assets/tokens.css")).build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(css.statusCode()).isEqualTo(200);
        assertThat(css.headers().firstValue("Content-Type").orElse("")).startsWith("text/css");
        var font = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/assets/fonts/plus-jakarta-sans-vietnamese-400-normal.woff2")).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(font.statusCode()).isEqualTo(200);
    }

    @Test
    void payPageRenders() throws Exception {
        var p = create();
        var res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/pay/" + p.text("paymentId")))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body()).contains("Cổng thanh toán thử nghiệm").contains("không trừ tiền thật").contains("170.000");
    }

    @Test
    void refundOnlyAfterSuccess() {
        var p = create();
        String id = p.text("paymentId");
        assertThat(http.post("/api/payments/" + id + "/refund", null, signed(id)).status()).isEqualTo(409);
        simulate(id, "success");
        assertThat(http.post("/api/payments/" + id + "/refund", null, signed(id)).text("status")).isEqualTo("REFUNDED");
    }

    @Test
    void encodedInternalPathRejectedWithoutToken() throws Exception {
        var res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/%69nternal/merchants/" + merchant))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"name\":\"x\",\"secret\":\"hacked\"}")).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(res.statusCode()).isIn(401, 403);
    }

    @Test
    void refundTwiceIsIdempotent() {
        var p = create();
        String id = p.text("paymentId");
        simulate(id, "success");
        http.post("/api/payments/" + id + "/refund", null, signed(id));
        var again = http.post("/api/payments/" + id + "/refund", null, signed(id));
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.text("status")).isEqualTo("REFUNDED");
    }

    @Test
    void getRequiresSignature() {
        var p = create();
        assertThat(http.get("/api/payments/" + p.text("paymentId"), Map.of("X-Merchant-Code", merchant, "X-Signature", "x")).status())
                .isEqualTo(401);
    }

    @Test
    void merchantCancelPendingPayment() throws Exception {
        var p = create();
        String id = p.text("paymentId");
        assertThat(http.post("/api/payments/" + id + "/cancel", null, signed(id)).text("status")).isEqualTo("CANCELLED");
        drain();
        assertThat(receiver.statuses()).containsExactly("CANCELLED");
        var res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/pay/" + id)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(res.body()).contains("Giao dịch đã hủy");
    }

    @Test
    void merchantCancelAfterSuccessKeepsSuccess() {
        var p = create();
        String id = p.text("paymentId");
        simulate(id, "success");
        assertThat(http.post("/api/payments/" + id + "/cancel", null, signed(id)).text("status")).isEqualTo("SUCCESS");
    }

    @Test
    void merchantCancelBadSignatureIs401() {
        var p = create();
        String id = p.text("paymentId");
        assertThat(http.post("/api/payments/" + id + "/cancel", null, Map.of("X-Merchant-Code", merchant, "X-Signature", "sai")).status())
                .isEqualTo(401);
    }
}
