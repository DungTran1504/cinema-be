package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.jobs.InvariantMetrics;
import com.cinema.booking.support.BookingTestBase;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class InvariantMetricsTest extends BookingTestBase {

    @Autowired
    InvariantMetrics invariants;

    @Autowired
    MeterRegistry registry;

    @Test
    void invariantGaugesZeroOnHealthyData() {
        var t = tenant();
        var st = openShowtime(t, 3);
        var h = holdOnline(t, st, st.seat(1));
        webhook(t, createOrder(t, h), "SUCCESS");
        invariants.refresh();
        assertThat(registry.get("booking.double_sold_seats").gauge().value()).isZero();
        assertThat(registry.get("booking.paid_orders_missing_tickets").gauge().value()).isZero();
        assertThat(registry.get("booking.stuck_pending_orders").gauge().value()).isZero();
    }
}
