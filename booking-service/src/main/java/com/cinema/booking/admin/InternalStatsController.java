package com.cinema.booking.admin;

import com.cinema.booking.jobs.InvariantMetrics;
import com.cinema.booking.jobs.JobsDb;
import com.cinema.common.db.Sql;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Số liệu cho màn quản trị nền tảng. Dùng kết nối job vì cần đếm xuyên rạp. */
@RestController
class InternalStatsController {

    /** {@code tenants} chỉ có rạp đã bán từ {@code from}; {@code stuck} là null khi chưa đo lần nào từ lúc khởi động. */
    record PlatformStats(List<TenantStats> tenants, long previousTickets, Payments payments, InvariantMetrics.Stuck stuck) {
    }

    record TenantStats(UUID tenantId, long tickets, long revenue) {
    }

    record Payments(long failed, long total) {
    }

    private final JobsDb jobs;
    private final InvariantMetrics invariants;

    InternalStatsController(JobsDb jobs, InvariantMetrics invariants) {
        this.jobs = jobs;
        this.invariants = invariants;
    }

    @GetMapping("/internal/stats/platform")
    PlatformStats platform(@RequestParam Instant from, @RequestParam Instant previousFrom, @RequestParam Instant previousTo,
                           @RequestParam Instant since) {
        return new PlatformStats(tenants(from), tickets(previousFrom, previousTo), payments(since), invariants.stuck());
    }

    /** Cùng cách tính với ReportController. Đếm vé bằng truy vấn con: join thì tiền nhân theo số ghế, và Postgres quét cả bảng vé. */
    private List<TenantStats> tenants(Instant from) {
        return jobs.jdbc().sql("""
                        select o.tenant_id, sum(o.amount) as revenue,
                               sum((select count(*) from ticket t where t.order_id = o.id and t.status <> 'VOID')) as tickets
                        from orders o where o.status = 'PAID' and o.paid_at >= ? group by o.tenant_id""")
                .param(Sql.ts(from))
                .query((rs, i) -> new TenantStats(rs.getObject("tenant_id", UUID.class), rs.getLong("tickets"), rs.getLong("revenue"))).list();
    }

    private long tickets(Instant from, Instant to) {
        return jobs.jdbc().sql("""
                        select coalesce(sum((select count(*) from ticket t where t.order_id = o.id and t.status <> 'VOID')), 0)
                        from orders o where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ?""")
                .params(Sql.ts(from), Sql.ts(to)).query(Long.class).single();
    }

    private Payments payments(Instant since) {
        return jobs.jdbc().sql("""
                        select count(*) filter (where status = 'FAILED') as failed, count(*) as total
                        from payment where created_at >= ? and status in ('SUCCESS', 'FAILED')""")
                .param(Sql.ts(since)).query((rs, i) -> new Payments(rs.getLong("failed"), rs.getLong("total"))).single();
    }
}
