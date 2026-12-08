package com.cinema.booking.jobs;

import com.cinema.booking.hold.HoldService;
import com.cinema.common.db.Sql;
import com.cinema.common.logging.LogFields;
import com.cinema.common.tenant.TenantContext;
import java.time.Clock;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nhả ghế giữ quá hạn để sơ đồ ghế cập nhật kịp (tính đúng đã nằm ở câu UPDATE khi giữ ghế). */
@Component
public class HoldExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryJob.class);

    private record Target(UUID tenantId, UUID showtimeId) {
    }

    private final JobsDb jobs;
    private final HoldService holds;
    private final Clock clock;

    public HoldExpiryJob(JobsDb jobs, HoldService holds, Clock clock) {
        this.jobs = jobs;
        this.holds = holds;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${cinema.jobs.interval:15s}")
    @SchedulerLock(name = "hold-expiry")
    public void run() {
        var now = Sql.ts(clock.instant());
        var targets = jobs.jdbc().sql("""
                        select tenant_id, showtime_id from seat_inventory where status = 'HELD' and hold_expires_at < ?
                        union
                        select tenant_id, showtime_id from hold where status = 'ACTIVE' and expires_at < ?""")
                .params(now, now).query((rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class))).list();
        for (Target t : targets) {
            TenantContext.set(t.tenantId());
            LogFields.put(LogFields.SHOWTIME, t.showtimeId());
            try {
                holds.releaseExpired(t.showtimeId());
            } catch (RuntimeException e) {
                log.warn("Nhả ghế hết hạn suất {} lỗi: {}", t.showtimeId(), e.toString());
            } finally {
                TenantContext.clear();
                LogFields.clear();
            }
        }
    }
}
