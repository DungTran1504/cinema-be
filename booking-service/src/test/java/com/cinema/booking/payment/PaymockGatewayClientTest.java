package com.cinema.booking.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cinema.common.web.ApiException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PaymockGatewayClientTest {

    HttpServer server;
    PaymockGatewayClient client;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/payments/P404", ex -> respond(ex, 404, "{\"code\":\"NOT_FOUND\"}"));
        server.createContext("/api/payments/P401", ex -> respond(ex, 401, ""));
        server.createContext("/api/payments/P500", ex -> respond(ex, 500, "lỗi"));
        server.start();
        client = new PaymockGatewayClient("http://127.0.0.1:" + server.getAddress().getPort(), JsonMapper.builder().build());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            ex.getResponseBody().write(bytes);
        }
        ex.close();
    }

    @Test
    void createSendsOrderCodeAndDescription() {
        var seen = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext("/api/payments", ex -> {
            seen.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(ex, 201, "{\"paymentId\":\"PM1\",\"payUrl\":\"http://pay/PM1\"}");
        });
        client.create(new PaymentRequest("M1", "s", "o1", 190000, "http://r/", "http://ipn", 900, "MX7K3Q9P", "Vé xem phim · 2 ghế"));
        var body = JsonMapper.builder().build().readTree(seen.get());
        assertThat(body.path("orderCode").asString()).isEqualTo("MX7K3Q9P");
        assertThat(body.path("description").asString()).isEqualTo("Vé xem phim · 2 ghế");
    }

    @Test
    void unknownPaymentIsReportedAsNotFound() {
        assertThat(client.get("M1", "s", "P404").status()).isEqualTo("NOT_FOUND");
    }

    @Test
    void rejectedCallIsNotTreatedAsTransient() {
        assertThatThrownBy(() -> client.refund("M1", "s", "P401"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("PAYMENT_GATEWAY_REJECTED"));
    }

    @Test
    void serverErrorStaysTransient() {
        assertThatThrownBy(() -> client.get("M1", "s", "P500"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("PAYMENT_GATEWAY_UNAVAILABLE"));
    }

    @Test
    void cancelSendsSignedRequest() {
        var path = new java.util.concurrent.atomic.AtomicReference<String>();
        var merchant = new java.util.concurrent.atomic.AtomicReference<String>();
        var signature = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext("/api/payments/PM1/cancel", ex -> {
            path.set(ex.getRequestURI().getPath());
            merchant.set(ex.getRequestHeaders().getFirst("X-Merchant-Code"));
            signature.set(ex.getRequestHeaders().getFirst("X-Signature"));
            respond(ex, 200, "{\"status\":\"CANCELLED\"}");
        });
        assertThat(client.cancel("M1", "s", "PM1")).isEqualTo("CANCELLED");
        assertThat(path.get()).isEqualTo("/api/payments/PM1/cancel");
        assertThat(merchant.get()).isEqualTo("M1");
        assertThat(signature.get()).isEqualTo(com.cinema.common.crypto.Hmac.sign("s", "PM1"));
    }
}
