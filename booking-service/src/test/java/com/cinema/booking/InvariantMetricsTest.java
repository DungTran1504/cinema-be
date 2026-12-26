package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.jobs.InvariantMetrics;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.db.Sql;
import com.cinema.testsupport.OwnerSql;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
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

    /** Vé đã hủy mà tiền chưa về khách: người vận hành phải thấy, không chỉ có dòng log. */
    @Test
    void refundsOwedTooLongAreCounted() {
        var t = tenant();
        var st = openShowtime(t, 3);
        double before = stuckRefunds();
        for (String status : List.of("REFUND_PENDING", "PAID_NO_SEAT")) {
            UUID order = UUID.fromString(createOrder(t, holdOnline(t, st, st.seat(status.length() % 3 + 1))).text("id"));
            OwnerSql.update("update orders set status = ?, updated_at = ? where id = ?", status,
                    Sql.ts(clock.instant().minus(Duration.ofMinutes(10))), order);
            assertThat(stuckRefunds()).as(status + " vừa đủ 10 phút").isEqualTo(before);
            OwnerSql.update("update orders set updated_at = ? where id = ?", Sql.ts(clock.instant().minus(Duration.ofSeconds(601))), order);
            assertThat(stuckRefunds()).as(status).isEqualTo(before + 1);
            OwnerSql.update("update orders set status = 'REFUNDED' where id = ?", order);
        }
    }

    private double stuckRefunds() {
        invariants.refresh();
        return registry.get("booking.stuck_refunds").gauge().value();
    }
}
