package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

class TenantIsolationBookingTest extends BookingTestBase {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private long countSeats(java.util.UUID showtime) {
        Long n = tx.execute(s -> jdbc.sql("select count(*) from seat_inventory where showtime_id = ?").param(showtime).query(Long.class).single());
        return n == null ? -1 : n;
    }

    @Test
    void appRoleSeesOnlyCurrentTenantRows() {
        var a = tenant();
        var b = tenant();
        var st = openShowtime(a, 5);
        TenantContext.set(b.id());
        assertThat(countSeats(st.showtimeId())).isZero();
        TenantContext.set(a.id());
        assertThat(countSeats(st.showtimeId())).isEqualTo(5L);
    }
}
