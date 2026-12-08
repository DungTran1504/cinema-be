package com.cinema.booking.admin;

import com.cinema.booking.jobs.JobsDb;
import com.cinema.common.db.Sql;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Số vé theo rạp từ một mốc (cho màn quản trị nền tảng). Dùng kết nối job vì cần đếm xuyên rạp. */
@RestController
class InternalStatsController {

    private final JobsDb jobs;

    InternalStatsController(JobsDb jobs) {
        this.jobs = jobs;
    }

    @GetMapping("/internal/stats/tickets")
    Map<String, Long> tickets(@RequestParam Instant from) {
        Map<String, Long> result = new LinkedHashMap<>();
        jobs.jdbc().sql("""
                        select o.tenant_id, count(*) from ticket t join orders o on o.id = t.order_id
                        where t.status <> 'VOID' and o.paid_at >= ? group by o.tenant_id""")
                .param(Sql.ts(from)).query(rs -> {
                    result.put(rs.getString(1), rs.getLong(2));
                });
        return result;
    }
}
