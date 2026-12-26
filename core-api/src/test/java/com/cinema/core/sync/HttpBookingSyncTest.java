package com.cinema.core.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class HttpBookingSyncTest {

    /** Ghim dạng gửi đi: các test khác dùng bản giả nên không thấy nếu tên trường lệch với booking-service. */
    @Test
    void onlineSalesRequestMatchesBookingEndpoint() throws Exception {
        var request = new AtomicReference<String>();
        var body = new AtomicReference<JsonNode>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            request.set(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + ex.getRequestHeaders().getFirst("X-Internal-Token"));
            body.set(JsonMapper.builder().build().readTree(ex.getRequestBody().readAllBytes()));
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        server.start();
        try {
            UUID tenant = UUID.randomUUID();
            UUID show = UUID.randomUUID();
            new HttpBookingSync("http://127.0.0.1:" + server.getAddress().getPort(), "token", Clock.systemUTC())
                    .setOnlineSales(tenant, List.of(show), false);
            assertThat(request.get()).isEqualTo("POST /internal/showtimes/online-sales token");
            assertThat(body.get()).isEqualTo(JsonMapper.builder().build().readTree(
                    "{\"tenantId\":\"" + tenant + "\",\"showtimeIds\":[\"" + show + "\"],\"enabled\":false}"));
        } finally {
            server.stop(0);
        }
    }
}
