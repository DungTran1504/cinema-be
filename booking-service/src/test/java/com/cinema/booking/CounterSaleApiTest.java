package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class CounterSaleApiTest extends BookingTestBase {

    @Test
    void cashierSellsHeldSeatsImmediately() {
        var t = tenant();
        var st = openShowtime(t, 5);
        UUID cashier = UUID.randomUUID();
        var h = holdAsCashier(t, cashier, st, st.seat(1), st.seat(2));
        var o = counterOrder(t, cashier, h, "CASH");
        assertThat(o.status()).isEqualTo(201);
        assertThat(o.text("status")).isEqualTo("PAID");
        assertThat(o.text("channel")).isEqualTo("COUNTER");
        assertThat(o.text("paymentMethod")).isEqualTo("CASH");
        assertThat(o.body().path("tickets").size()).isEqualTo(2);
        o.body().path("tickets").forEach(tk -> assertThat(tk.path("qr").asString()).startsWith("T."));
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("SOLD");
    }

    @Test
    void cashierCannotConfirmAnotherCashiersHold() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var h = holdAsCashier(t, UUID.randomUUID(), st, st.seat(1));
        assertThat(counterOrder(t, UUID.randomUUID(), h, "CASH").status()).isEqualTo(403);
    }

    @Test
    void onlinePaymentMethodRejectedAtCounter() {
        var t = tenant();
        var st = openShowtime(t, 5);
        UUID cashier = UUID.randomUUID();
        var h = holdAsCashier(t, cashier, st, st.seat(1));
        assertThat(counterOrder(t, cashier, h, "ONLINE").code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void onlineAndCounterRaceOnlyOneSells() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 5);
        UUID cashier = UUID.randomUUID();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            pool.submit(() -> {
                var h = holdOnline(t, st, st.seat(1));
                if (h.status() == 201) {
                    webhook(t, createOrder(t, h), "SUCCESS");
                }
            });
            pool.submit(() -> {
                var h = holdAsCashier(t, cashier, st, st.seat(1));
                if (h.status() == 201) {
                    counterOrder(t, cashier, h, "CASH");
                }
            });
            pool.shutdown();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(OwnerSql.count("select count(*) from ticket where showtime_id = ? and seat_id = ? and status <> 'VOID'",
                st.showtimeId(), st.seat(1))).isEqualTo(1L);
    }

    @Test
    void checkerCannotSellAtCounter() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var r = http.post("/api/v1/booking/holds", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(st.seat(1))),
                com.cinema.testsupport.TestHttp.bearer(staffJwt(t, "TICKET_CHECKER")));
        assertThat(r.status()).isEqualTo(403);
    }
}
