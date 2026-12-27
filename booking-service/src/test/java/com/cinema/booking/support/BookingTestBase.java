package com.cinema.booking.support;

import com.cinema.testsupport.CinemaContainers;
import com.cinema.testsupport.MutableClock;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CinemaContainers.class, BookingTestConfig.class})
public abstract class BookingTestBase {

    public static final String INTERNAL = "test-internal-token";

    @Value("${local.server.port}")
    protected int port;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected FakePaymentGateway gateway;

    protected TestHttp http;

    /** Payload mở bán gần nhất (để thử gửi lại). */
    protected Map<String, Object> lastInventoryBody;

    @BeforeEach
    void setUpBase() {
        http = new TestHttp(port);
        clock.setInstant(Instant.now());
        gateway.reset();
    }

    protected static Map<String, String> internal() {
        return Map.of("X-Internal-Token", INTERNAL);
    }

    protected static String unique(String prefix) {
        return prefix + "-" + Long.toString(ThreadLocalRandom.current().nextLong(1L << 40), 36);
    }

    /** Tạo rạp qua API nội bộ (như core-api đồng bộ sang). */
    protected TenantRef tenant() {
        UUID id = UUID.randomUUID();
        String slug = unique("rap");
        String merchant = "M" + Long.toString(ThreadLocalRandom.current().nextLong(1L << 40), 36).toUpperCase();
        String secret = "secret-" + slug;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("slug", slug);
        body.put("name", "Rạp " + slug);
        body.put("status", "ACTIVE");
        body.put("holdMinutes", 10);
        body.put("maxSeatsPerHold", 8);
        body.put("merchantCode", merchant);
        body.put("merchantSecret", secret);
        var r = http.put("/internal/tenants/" + id, body, internal());
        if (r.status() != 204) {
            throw new IllegalStateException("tạo rạp lỗi " + r.status() + " " + r.body());
        }
        return new TenantRef(id, slug, merchant, secret);
    }

    /** Bật/tắt bán online của rạp, đồng bộ như core-api. */
    protected void setOnlineSales(TenantRef t, boolean on) {
        syncTenant(t, "ACTIVE", on);
    }

    protected void syncTenant(TenantRef t, String status, boolean onlineSales) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", t.id());
        body.put("slug", t.slug());
        body.put("name", "Rạp " + t.slug());
        body.put("status", status);
        body.put("holdMinutes", 10);
        body.put("maxSeatsPerHold", 8);
        body.put("merchantCode", t.merchantCode());
        body.put("merchantSecret", t.merchantSecret());
        body.put("onlineSalesEnabled", onlineSales);
        var r = http.put("/internal/tenants/" + t.id(), body, internal());
        if (r.status() != 204) {
            throw new IllegalStateException("đồng bộ rạp lỗi " + r.status() + " " + r.body());
        }
    }

    /** Mở bán một suất: ghế 0 thường 75k, ghế 1 VIP 95k, còn lại thường; {@code blocked} ghế cuối bị khóa. */
    protected Opened openShowtime(TenantRef t, int seats, int blocked, Instant startsAt) {
        return openShowtime(t, seats, blocked, startsAt, true);
    }

    /** Mở bán như core-api trước bản vá 4b: không có thông tin phim chụp lại. */
    protected Opened openShowtimeLegacy(TenantRef t, int seats) {
        return openShowtime(t, seats, 0, clock.instant().plusSeconds(3 * 24 * 3600), false);
    }

    private Opened openShowtime(TenantRef t, int seats, int blocked, Instant startsAt, boolean movieSnapshot) {
        UUID showtimeId = UUID.randomUUID();
        UUID cinemaId = UUID.randomUUID();
        List<UUID> seatIds = new ArrayList<>();
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < seats; i++) {
            UUID sid = UUID.randomUUID();
            seatIds.add(sid);
            boolean vip = i == 1;
            Map<String, Object> seat = new LinkedHashMap<>();
            seat.put("seatId", sid);
            seat.put("label", (char) ('A' + i / 10) + String.valueOf(i % 10 + 1));
            seat.put("type", vip ? "VIP" : "NORMAL");
            seat.put("price", vip ? 95000 : 75000);
            seat.put("blocked", i >= seats - blocked);
            seat.put("row", i / 10);
            seat.put("col", i % 10);
            seat.put("span", 1);
            list.add(seat);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", t.id());
        body.put("cinemaId", cinemaId);
        body.put("cinemaName", "Cụm 1");
        body.put("roomName", "Phòng 1");
        body.put("movieTitle", "Hành Tinh Cuối Cùng");
        body.put("startsAt", startsAt);
        body.put("salesCloseAt", startsAt.plusSeconds(15 * 60));
        body.put("rows", (seats + 9) / 10);
        body.put("cols", 10);
        List<String> labels = new ArrayList<>();
        for (int r = 0; r < (seats + 9) / 10; r++) {
            labels.add(String.valueOf((char) ('A' + r)));
        }
        body.put("rowLabels", labels);
        body.put("seats", list);
        if (movieSnapshot) {
            body.put("format", "2D");
            body.put("language", "SUB");
            body.put("ageRating", "T13");
            body.put("posterUrl", "https://img.example.com/htcc.jpg");
        }
        lastInventoryBody = body;
        var r = http.put("/internal/showtimes/" + showtimeId + "/inventory", body, internal());
        if (r.status() != 204) {
            throw new IllegalStateException("mở bán lỗi " + r.status() + " " + r.body());
        }
        return new Opened(showtimeId, cinemaId, seatIds);
    }

    protected Opened openShowtime(TenantRef t, int seats) {
        return openShowtime(t, seats, 0, clock.instant().plusSeconds(3 * 24 * 3600));
    }

    protected TestResponse holdOnline(TenantRef t, Opened st, UUID... seats) {
        return http.post("/api/v1/booking/holds", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(seats)), t.header());
    }

    protected TestResponse holdOnlineFromIp(TenantRef t, Opened st, String ip, UUID... seats) {
        return http.post("/api/v1/booking/holds", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(seats)),
                Map.of("X-Tenant", t.slug(), "X-Forwarded-For", ip));
    }

    protected TestResponse addSeats(TenantRef t, TestResponse hold, UUID... seats) {
        return addSeatsWithToken(t, hold.text("holdId"), hold.text("holdToken"), seats);
    }

    protected TestResponse addSeatsWithToken(TenantRef t, String holdId, String token, UUID... seats) {
        return http.post("/api/v1/booking/holds/" + holdId + "/seats", Map.of("seatIds", List.of(seats)),
                Map.of("X-Tenant", t.slug(), "X-Hold-Token", token));
    }

    protected TestResponse removeSeat(TenantRef t, TestResponse hold, UUID seat) {
        return http.delete("/api/v1/booking/holds/" + hold.text("holdId") + "/seats/" + seat,
                Map.of("X-Tenant", t.slug(), "X-Hold-Token", hold.text("holdToken")));
    }

    protected static String cashierJwt(TenantRef t, UUID userId) {
        return com.cinema.testsupport.TestJwt.issue(userId, t.id(), List.of("CASHIER"), List.of());
    }

    protected TestResponse holdAsCashier(TenantRef t, UUID cashier, Opened st, UUID... seats) {
        return http.post("/api/v1/booking/holds", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(seats)),
                TestHttp.bearer(cashierJwt(t, cashier)));
    }

    protected TestResponse createOrder(TenantRef t, TestResponse hold) {
        return createOrder(t, hold, "http://" + t.slug() + ".localhost:4200/orders");
    }

    protected TestResponse createOrder(TenantRef t, TestResponse hold, String returnUrl) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("holdId", hold.text("holdId"));
        body.put("customerName", "Nguyễn Văn A");
        body.put("phone", "0901234567");
        body.put("email", "a@example.com");
        body.put("returnUrl", returnUrl);
        return http.post("/api/v1/booking/orders", body, Map.of("X-Tenant", t.slug(), "X-Hold-Token", hold.text("holdToken")));
    }

    /** Như createOrder nhưng đè khoá theo {@code overrides}; giá trị null thì bỏ khoá. */
    protected TestResponse createOrderWith(TenantRef t, TestResponse hold, Map<String, Object> overrides) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("holdId", hold.text("holdId"));
        body.put("customerName", "Nguyễn Văn A");
        body.put("phone", "0901234567");
        body.put("email", "a@example.com");
        body.put("returnUrl", "http://" + t.slug() + ".localhost:4200/orders");
        overrides.forEach((k, v) -> {
            if (v == null) {
                body.remove(k);
            } else {
                body.put(k, v);
            }
        });
        return http.post("/api/v1/booking/orders", body, Map.of("X-Tenant", t.slug(), "X-Hold-Token", hold.text("holdToken")));
    }

    protected TestResponse getOrder(TenantRef t, TestResponse hold, String orderId) {
        return http.get("/api/v1/booking/orders/" + orderId, Map.of("X-Tenant", t.slug(), "X-Hold-Token", hold.text("holdToken")));
    }

    protected String webhookBody(TenantRef t, TestResponse order, String status, long amount, String eventId) {
        return "{\"eventId\":\"" + eventId + "\",\"paymentId\":\"" + order.text("paymentId") + "\",\"merchantCode\":\""
                + t.merchantCode() + "\",\"orderRef\":\"" + order.text("id") + "\",\"status\":\"" + status + "\",\"amount\":" + amount
                + ",\"occurredAt\":\"" + clock.instant() + "\"}";
    }

    protected TestResponse sendWebhook(TenantRef t, String body) {
        return sendWebhook(body, com.cinema.common.crypto.Hmac.sign(t.merchantSecret(), body));
    }

    protected TestResponse sendWebhook(String body, String signature) {
        return http.post("/api/v1/booking/payments/webhook", body, Map.of("X-Signature", signature));
    }

    protected TestResponse webhook(TenantRef t, TestResponse order, String status) {
        return sendWebhook(t, webhookBody(t, order, status, order.body().path("amount").asLong(), UUID.randomUUID().toString()));
    }

    protected static String staffJwt(TenantRef t, String role, UUID... cinemas) {
        return com.cinema.testsupport.TestJwt.issue(UUID.randomUUID(), t.id(), List.of(role), List.of(cinemas));
    }

    protected TestResponse counterOrder(TenantRef t, UUID cashier, TestResponse hold, String method) {
        return http.post("/api/v1/booking/counter/orders", Map.of("holdId", hold.text("holdId"), "paymentMethod", method),
                TestHttp.bearer(cashierJwt(t, cashier)));
    }

    /** Đơn online đã thanh toán; trả về body đơn (có qr). */
    protected TestResponse paidOnlineOrder(TenantRef t, Opened st, UUID... seats) {
        var h = holdOnline(t, st, seats);
        var o = createOrder(t, h);
        webhook(t, o, "SUCCESS");
        return getOrder(t, h, o.text("id"));
    }

    protected TestResponse checkin(TenantRef t, String qr, UUID showtimeId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qr", qr);
        if (showtimeId != null) {
            body.put("showtimeId", showtimeId);
        }
        return http.post("/api/v1/booking/checkin", body, TestHttp.bearer(staffJwt(t, "TICKET_CHECKER")));
    }

    protected static String statusOf(UUID showtimeId, UUID seatId) {
        return OwnerSql.string("select status from seat_inventory where showtime_id = ? and seat_id = ?", showtimeId, seatId);
    }

    protected TestResponse get(String path, Map<String, String> headers) {
        return http.get(path, headers);
    }

    public record TenantRef(UUID id, String slug, String merchantCode, String merchantSecret) {

        public Map<String, String> header() {
            return Map.of("X-Tenant", slug);
        }
    }

    public record Opened(UUID showtimeId, UUID cinemaId, List<UUID> seatIds) {

        public UUID seat(int n) {
            return seatIds.get(n - 1);
        }
    }
}
