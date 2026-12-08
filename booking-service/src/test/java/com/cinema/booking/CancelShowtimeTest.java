package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CancelShowtimeTest extends BookingTestBase {

    private int cancel(Opened st) {
        return http.post("/internal/showtimes/" + st.showtimeId() + "/cancel", null, internal()).status();
    }

    @Test
    void cancelReleasesHeldSeatsAndBlocksOnlineOrder() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var h = holdOnline(t, st, st.seat(1));
        assertThat(cancel(st)).isEqualTo(204);
        assertThat(statusOf(st.showtimeId(), st.seat(1))).isEqualTo("AVAILABLE");
        assertThat(createOrder(t, h).status()).isNotEqualTo(201);
        assertThat(OwnerSql.count("select count(*) from orders where showtime_id = ?", st.showtimeId())).isZero();
    }

    @Test
    void counterCannotSellAfterCancel() {
        var t = tenant();
        var st = openShowtime(t, 5);
        UUID cashier = UUID.randomUUID();
        var h = holdAsCashier(t, cashier, st, st.seat(1));
        assertThat(cancel(st)).isEqualTo(204);
        assertThat(counterOrder(t, cashier, h, "CASH").status()).isNotEqualTo(201);
        assertThat(OwnerSql.count("select count(*) from ticket where showtime_id = ?", st.showtimeId())).isZero();
    }

    @Test
    void lateSuccessAfterCancelIsRefunded() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var h = holdOnline(t, st, st.seat(1));
        var o = createOrder(t, h);
        UUID orderId = UUID.fromString(o.text("id"));
        OwnerSql.update("update orders set status = 'EXPIRED' where id = ?", orderId);
        OwnerSql.update("""
                update seat_inventory set status = 'AVAILABLE', hold_id = null, held_by = null, hold_expires_at = null
                where showtime_id = ? and seat_id = ?""", st.showtimeId(), st.seat(1));
        assertThat(cancel(st)).isEqualTo(204);
        webhook(t, o, "SUCCESS");
        assertThat(OwnerSql.string("select status from orders where id = ?", orderId)).isEqualTo("REFUNDED");
        assertThat(OwnerSql.count("select count(*) from ticket where showtime_id = ?", st.showtimeId())).isZero();
    }
}
