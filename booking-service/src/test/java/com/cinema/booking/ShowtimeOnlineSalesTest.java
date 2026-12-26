package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Tắt bán online theo suất (phim ngừng chiếu): khách không mua được, quầy và đơn đã tạo không đổi. */
class ShowtimeOnlineSalesTest extends BookingTestBase {

    TenantRef t;
    Opened st;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 6);
    }

    private TestResponse sync(TenantRef owner, boolean enabled, UUID... showtimes) {
        return http.post("/internal/showtimes/online-sales",
                Map.of("tenantId", owner.id(), "showtimeIds", List.of(showtimes), "enabled", enabled), internal());
    }

    private void onlineSales(boolean enabled) {
        assertThat(sync(t, enabled, st.showtimeId()).status()).isEqualTo(204);
    }

    private static void assertClosed(TestResponse r) {
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("SALES_CLOSED");
        assertThat(r.text("message")).isEqualTo("Suất chiếu đã ngừng bán");
    }

    private static String flag(UUID showtimeId) {
        return OwnerSql.string("select online_sales from showtime_state where showtime_id = ?", showtimeId);
    }

    private TestResponse put(UUID showtimeId, Map<String, Object> changes) {
        var body = new HashMap<>(lastInventoryBody);
        body.putAll(changes);
        return http.put("/internal/showtimes/" + showtimeId + "/inventory", body, internal());
    }

    @Test
    void offBlocksOnlineHoldAndAddSeats() {
        var h = holdOnline(t, st, st.seat(1), st.seat(2));
        assertThat(h.status()).isEqualTo(201);
        onlineSales(false);

        assertClosed(holdOnline(t, st, st.seat(3)));
        assertClosed(addSeats(t, h, st.seat(3)));
        assertThat(statusOf(st.showtimeId(), st.seat(3))).isEqualTo("AVAILABLE");
        // Đang giữ thì vẫn bỏ ghế, nhả lượt được.
        assertThat(removeSeat(t, h, st.seat(2)).status()).isEqualTo(200);

        onlineSales(true);
        assertThat(addSeats(t, h, st.seat(3)).status()).isEqualTo(200);
        assertThat(holdOnline(t, st, st.seat(4)).status()).isEqualTo(201);
    }

    @Test
    void offBlocksOrderFromActiveHold() {
        var h = holdOnline(t, st, st.seat(1));
        onlineSales(false);
        assertClosed(createOrder(t, h));
        assertThat(gateway.requests()).isEmpty();
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");

        onlineSales(true);
        assertThat(createOrder(t, h).status()).isEqualTo(201);
    }

    @Test
    void offKeepsCounterSelling() {
        UUID cashier = UUID.randomUUID();
        UUID holdId = UUID.randomUUID();
        onlineSales(false);
        var body = Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(st.seat(1)), "holdId", holdId);
        var h = http.post("/api/v1/booking/holds", body, TestHttp.bearer(cashierJwt(t, cashier)));
        assertThat(h.status()).isEqualTo(201);
        var again = http.post("/api/v1/booking/holds", body, TestHttp.bearer(cashierJwt(t, cashier)));
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.text("holdId")).isEqualTo(holdId.toString());
        assertThat(http.post("/api/v1/booking/holds/" + holdId + "/seats", Map.of("seatIds", List.of(st.seat(2))),
                TestHttp.bearer(cashierJwt(t, cashier))).status()).isEqualTo(200);
        assertThat(holdAsCashier(t, UUID.randomUUID(), st, st.seat(3)).status()).isEqualTo(201);

        var o = counterOrder(t, cashier, h, "CASH");
        assertThat(o.status()).isEqualTo(201);
        assertThat(o.text("status")).isEqualTo("PAID");
        assertThat(o.body().path("tickets").size()).isEqualTo(2);
    }

    @Test
    void offKeepsPendingOrderPayable() {
        var h = holdOnline(t, st, st.seat(1));
        var o = createOrder(t, h);
        assertThat(o.status()).isEqualTo(201);
        onlineSales(false);

        var again = createOrder(t, h);
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.text("id")).isEqualTo(o.text("id"));

        assertThat(webhook(t, o, "SUCCESS").status()).isEqualTo(200);
        var paid = getOrder(t, h, o.text("id"));
        assertThat(paid.text("status")).isEqualTo("PAID");
        assertThat(paid.text("qr")).isNotBlank();
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("SOLD");
        assertThat(checkin(t, paid.text("qr"), st.showtimeId()).text("result")).isEqualTo("VALID");
    }

    @Test
    void syncIsRepeatableAndTouchesOnlyListedShowtimesOfTenant() {
        var sibling = openShowtime(t, 2);
        var other = tenant();
        var foreign = openShowtime(other, 2);

        for (int i = 0; i < 2; i++) {
            assertThat(sync(t, false, UUID.randomUUID(), foreign.showtimeId(), st.showtimeId()).status()).isEqualTo(204);
            assertThat(flag(st.showtimeId())).isEqualTo("false");
            assertThat(flag(sibling.showtimeId())).isEqualTo("true");
            assertThat(flag(foreign.showtimeId())).isEqualTo("true");
        }
        assertThat(holdOnline(other, foreign, foreign.seat(1)).status()).isEqualTo(201);
        assertThat(sync(t, false).status()).isEqualTo(204);
    }

    @Test
    void syncNeedsInternalTokenAndAllFields() {
        var body = Map.of("tenantId", t.id(), "showtimeIds", List.of(st.showtimeId()), "enabled", false);
        assertThat(http.post("/internal/showtimes/online-sales", body, Map.of()).status()).isEqualTo(401);
        for (String missing : body.keySet()) {
            var partial = new HashMap<String, Object>(body);
            partial.remove(missing);
            var r = http.post("/internal/showtimes/online-sales", partial, internal());
            assertThat(r.status()).as(missing).isEqualTo(400);
            assertThat(r.code()).as(missing).isEqualTo("VALIDATION_FAILED");
        }
        assertThat(flag(st.showtimeId())).isEqualTo("true");
    }

    @Test
    void openWithOnlineSalesOffSellsOnlyAtCounter() {
        var offline = new Opened(UUID.randomUUID(), st.cinemaId(), st.seatIds());
        assertThat(put(offline.showtimeId(), Map.of("onlineSales", false)).status()).isEqualTo(204);
        assertClosed(holdOnline(t, offline, offline.seat(1)));
        assertThat(holdAsCashier(t, UUID.randomUUID(), offline, offline.seat(1)).status()).isEqualTo(201);

        // Bản core-api cũ không gửi cờ, hoặc gửi null.
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
        var explicitNull = new HashMap<String, Object>();
        explicitNull.put("onlineSales", null);
        var online = new Opened(UUID.randomUUID(), st.cinemaId(), st.seatIds());
        assertThat(put(online.showtimeId(), explicitNull).status()).isEqualTo(204);
        assertThat(holdOnline(t, online, online.seat(1)).status()).isEqualTo(201);
    }

    /** Mở bán mất phản hồi rồi phim ngừng chiếu: mở lại chỉ khác mỗi cờ thì không vướng ghế đang giữ. */
    @Test
    void reopenTakesFlagFromNewPayload() {
        assertThat(holdOnline(t, st, st.seat(1)).status()).isEqualTo(201);
        assertThat(put(st.showtimeId(), Map.of("onlineSales", false)).status()).isEqualTo(204);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("HELD");
        assertClosed(holdOnline(t, st, st.seat(2)));

        // Bị từ chối thì cờ cũng giữ nguyên.
        assertThat(put(st.showtimeId(), Map.of("onlineSales", true, "roomName", "Phòng 9")).code()).isEqualTo("HAS_TICKETS");
        assertThat(flag(st.showtimeId())).isEqualTo("false");

        assertThat(put(st.showtimeId(), Map.of("onlineSales", true)).status()).isEqualTo(204);
        assertThat(holdOnline(t, st, st.seat(2)).status()).isEqualTo(201);
    }

    @Test
    void reopenWithEditedShowtimeTakesFlagToo() {
        assertThat(put(st.showtimeId(), Map.of("onlineSales", false, "roomName", "Phòng 9")).status()).isEqualTo(204);
        assertThat(OwnerSql.string("select room_name from showtime_state where showtime_id = ?", st.showtimeId())).isEqualTo("Phòng 9");
        assertClosed(holdOnline(t, st, st.seat(1)));
    }
}
