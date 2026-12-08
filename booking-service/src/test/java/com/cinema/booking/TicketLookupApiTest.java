package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class TicketLookupApiTest extends BookingTestBase {

    @ParameterizedTest
    @ValueSource(strings = {"0901 234 567", "+84901234567", "84-901-234-567"})
    void lookupMatchesPhoneInAnyFormat(String phone) {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var r = http.post("/api/v1/booking/tickets/lookup", Map.of("code", o.text("code"), "phone", phone), t.header());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("id")).isEqualTo(o.text("id"));
        assertThat(r.text("qr")).startsWith("O.");
    }

    @Test
    void wrongPhoneIs404() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        assertThat(http.post("/api/v1/booking/tickets/lookup", Map.of("code", o.text("code"), "phone", "0911111111"), t.header()).status())
                .isEqualTo(404);
    }

    @Test
    void otherTenantCannotLookup() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var other = tenant();
        assertThat(http.post("/api/v1/booking/tickets/lookup", Map.of("code", o.text("code"), "phone", "0901234567"), other.header()).status())
                .isEqualTo(404);
    }
}
