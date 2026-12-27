package com.cinema.core.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class HttpBookingSyncTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private record Sent(String request, JsonNode body) {
    }

    /** Ghim dạng gửi đi: các test khác dùng bản giả nên không thấy nếu tên trường lệch với booking-service. */
    private static Sent sent(Consumer<HttpBookingSync> call) throws Exception {
        return sent(Clock.systemUTC(), null, call);
    }

    private static Sent sent(Clock clock, String reply, Consumer<HttpBookingSync> call) throws Exception {
        var sent = new AtomicReference<Sent>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            sent.set(new Sent(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + ex.getRequestHeaders().getFirst("X-Internal-Token"),
                    JSON.readTree(ex.getRequestBody().readAllBytes())));
            if (reply == null) {
                ex.sendResponseHeaders(204, -1);
            } else {
                byte[] body = reply.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json");
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
            }
            ex.close();
        });
        server.start();
        try {
            call.accept(new HttpBookingSync("http://127.0.0.1:" + server.getAddress().getPort(), "token", clock));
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

    /** Mốc tính theo giờ VN: kỳ trước dừng ở cùng thời điểm trong tháng, tháng trước ngắn hơn thì dừng ở cuối tháng đó. */
    @ParameterizedTest
    @CsvSource({
            // 31/3, 10:00 giờ VN: tháng 2 chỉ có 28 ngày.
            "2026-03-31T03:00:00Z, 2026-02-28T17:00:00Z, 2026-01-31T17:00:00Z, 2026-02-28T17:00:00Z, 2026-03-30T03:00:00Z",
            // 1/1, 00:30 giờ VN: theo UTC vẫn là tháng 12.
            "2026-12-31T17:30:00Z, 2026-12-31T17:00:00Z, 2026-11-30T17:00:00Z, 2026-11-30T17:30:00Z, 2026-12-30T17:30:00Z",
            "2026-12-26T05:00:00Z, 2026-11-30T17:00:00Z, 2026-10-31T17:00:00Z, 2026-11-26T05:00:00Z, 2026-12-25T05:00:00Z"})
    void previousMonthStopsAtSameMoment(Instant now, String from, String previousFrom, String previousTo, String since) throws Exception {
        Sent s = sent(Clock.fixed(now, ZoneOffset.UTC), null, HttpBookingSync::platformStats);
        assertThat(s.request()).isEqualTo("GET /internal/stats/platform?from=" + from + "&previousFrom=" + previousFrom
                + "&previousTo=" + previousTo + "&since=" + since + " token");
    }

    @Test
    void platformStatsReadsBookingReply() throws Exception {
        UUID tenant = UUID.randomUUID();
        var got = new AtomicReference<PlatformStats>();
        sent(Clock.systemUTC(), "{\"tenants\":[{\"tenantId\":\"" + tenant + "\",\"tickets\":12,\"revenue\":1500000}],\"previousTickets\":9,"
                + "\"payments\":{\"failed\":3,\"total\":40},\"stuck\":null}", b -> got.set(b.platformStats()));
        assertThat(got.get()).isEqualTo(new PlatformStats(List.of(new PlatformStats.TenantStats(tenant, 12, 1_500_000)), 9,
                new PlatformStats.Payments(3, 40), null));
    }
}
