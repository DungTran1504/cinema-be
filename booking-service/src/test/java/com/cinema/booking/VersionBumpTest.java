package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Version chỉ tăng khi ghế thật sự đổi, để client không xin lại ảnh chụp thừa. */
class VersionBumpTest extends BookingTestBase {

    TenantRef t;
    Opened st;

    @BeforeEach
    void setUp() {
        t = tenant();
        st = openShowtime(t, 5);
    }

    private long version() {
        return OwnerSql.count("select version from showtime_state where showtime_id = ?", st.showtimeId());
    }

    @Test
    void holdingSeatsBumpsVersionOnce() {
        long v = version();
        holdOnline(t, st, st.seat(1), st.seat(2));
        assertThat(version()).isEqualTo(v + 1);
    }

    @Test
    void releasingHoldWithoutSeatsKeepsVersion() {
        var h = holdOnline(t, st, st.seat(1));
        removeSeat(t, h, st.seat(1));
        long v = version();
        var r = http.delete("/api/v1/booking/holds/" + h.text("holdId"), Map.of("X-Tenant", t.slug(), "X-Hold-Token", h.text("holdToken")));
        assertThat(r.status()).isEqualTo(204);
        assertThat(version()).isEqualTo(v);
    }

    @Test
    void rejectedWebhookKeepsVersion() {
        var h = holdOnline(t, st, st.seat(1));
        var o = createOrder(t, h);
        long v = version();
        sendWebhook(t, webhookBody(t, o, "SUCCESS", 1L, UUID.randomUUID().toString()));
        assertThat(version()).isEqualTo(v);
    }
}
