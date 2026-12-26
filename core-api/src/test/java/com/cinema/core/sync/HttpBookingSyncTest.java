package com.cinema.core.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class HttpBookingSyncTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private record Sent(String request, JsonNode body) {
    }

    /** Ghim dạng gửi đi: các test khác dùng bản giả nên không thấy nếu tên trường lệch với booking-service. */
    private static Sent sent(Consumer<HttpBookingSync> call) throws Exception {
        var sent = new AtomicReference<Sent>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            sent.set(new Sent(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + ex.getRequestHeaders().getFirst("X-Internal-Token"),
                    JSON.readTree(ex.getRequestBody().readAllBytes())));
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        server.start();
        try {
            call.accept(new HttpBookingSync("http://127.0.0.1:" + server.getAddress().getPort(), "token", Clock.systemUTC()));
            return sent.get();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void onlineSalesRequestMatchesBookingEndpoint() throws Exception {
        UUID tenant = UUID.randomUUID();
        UUID show = UUID.randomUUID();
        Sent s = sent(b -> b.setOnlineSales(tenant, List.of(show), false));
        assertThat(s.request()).isEqualTo("POST /internal/showtimes/online-sales token");
        assertThat(s.body()).isEqualTo(JSON.readTree(
                "{\"tenantId\":\"" + tenant + "\",\"showtimeIds\":[\"" + show + "\"],\"enabled\":false}"));
    }

    /** Booking coi thiếu trường là bán online, nên lệch tên sẽ không báo lỗi gì. */
    @Test
    void openInventorySendsOnlineSales() throws Exception {
        UUID show = UUID.randomUUID();
        Sent s = sent(b -> b.openInventory(show, new InventoryPayload(UUID.randomUUID(), UUID.randomUUID(), "Cụm 1", "Phòng 1", "Phim A",
                Instant.EPOCH, Instant.EPOCH, 1, 1, List.of("A"), List.of(), "2D", "Phụ đề", "T13", null, false)));
        assertThat(s.request()).isEqualTo("PUT /internal/showtimes/" + show + "/inventory token");
        assertThat(s.body().path("onlineSales").isBoolean()).isTrue();
        assertThat(s.body().path("onlineSales").asBoolean()).isFalse();
    }
}
