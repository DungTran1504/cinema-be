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
}
