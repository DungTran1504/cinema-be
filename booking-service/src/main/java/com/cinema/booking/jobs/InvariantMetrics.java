package com.cinema.booking.jobs;

import com.cinema.common.db.Sql;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Đo các bất biến của spec §8.6; mọi giá trị khác 0 là lỗi nghiêm trọng. */
@Component
public class InvariantMetrics {

    public record Stuck(long refunds, long pendingOrders, long doubleSold, long missingTickets) {
    }

    private final JobsDb jobs;
    private final Clock clock;
    private final AtomicLong doubleSold = new AtomicLong();
    private final AtomicLong missingTickets = new AtomicLong();
    private final AtomicLong stuckPending = new AtomicLong();
    private final AtomicLong stuckRefunds = new AtomicLong();
    private volatile Stuck last;

    public InvariantMetrics(JobsDb jobs, Clock clock, MeterRegistry registry) {
        this.jobs = jobs;
        this.clock = clock;
        Gauge.builder("booking.double_sold_seats", doubleSold, AtomicLong::get).register(registry);
        Gauge.builder("booking.paid_orders_missing_tickets", missingTickets, AtomicLong::get).register(registry);
        Gauge.builder("booking.stuck_pending_orders", stuckPending, AtomicLong::get).register(registry);
        Gauge.builder("booking.stuck_refunds", stuckRefunds, AtomicLong::get).register(registry);
    }

    @Scheduled(fixedDelayString = "${cinema.jobs.invariant-interval:30s}")
    public void refresh() {
        var jdbc = jobs.jdbc();
        doubleSold.set(jdbc.sql("""
                select count(*) from (select 1 from ticket where status <> 'VOID' group by showtime_id, seat_id having count(*) > 1) x""")
                .query(Long.class).single());
        missingTickets.set(jdbc.sql("""
                select count(*) from orders o where o.status = 'PAID'
                and (select count(*) from ticket t where t.order_id = o.id) < (select count(*) from order_seat s where s.order_id = o.id)""")
                .query(Long.class).single());
        stuckPending.set(jdbc.sql("select count(*) from orders where status = 'PENDING_PAYMENT' and payment_expires_at < ?")
                .param(Sql.ts(clock.instant().minus(Duration.ofMinutes(5)))).query(Long.class).single());
        // Khách đã hết vé mà tiền chưa về: job thử lại 15 giây một lần, quá 10 phút là phải có người xem.
        stuckRefunds.set(jdbc.sql("select count(*) from orders where status in ('PAID_NO_SEAT', 'REFUND_PENDING') and updated_at < ?")
                .param(Sql.ts(clock.instant().minus(Duration.ofMinutes(10)))).query(Long.class).single());
        last = new Stuck(stuckRefunds.get(), stuckPending.get(), doubleSold.get(), missingTickets.get());
    }

    /** Số của lần đo trọn vẹn gần nhất, không truy vấn lại; null khi chưa đo lần nào (0 sẽ bị hiểu là không có đơn kẹt). */
    public Stuck stuck() {
        return last;
    }
}
