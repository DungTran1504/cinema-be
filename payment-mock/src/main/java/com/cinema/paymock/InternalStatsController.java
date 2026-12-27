package com.cinema.paymock;

import com.cinema.common.db.Sql;
import com.cinema.paymock.chaos.ChaosRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Số liệu cổng thanh toán cho màn quản trị nền tảng. */
@RestController
class InternalStatsController {

    /** {@code chaosUrl} trống khi công tắc nút vặn tắt; {@code webhooks} theo mã merchant, chỉ có rạp có webhook trong 24 giờ. */
    record PaymockStats(String chaosUrl, boolean chaosOn, Map<String, Webhooks> webhooks) {
    }

    record Webhooks(long sent, long total) {
    }

    private final JdbcClient jdbc;
    private final ChaosRepository chaos;
    private final Clock clock;
    private final String chaosUrl;

    InternalStatsController(JdbcClient jdbc, ChaosRepository chaos, Clock clock, @Value("${paymock.public-base-url}") String publicBaseUrl) {
        this.jdbc = jdbc;
        this.chaos = chaos;
        this.clock = clock;
        this.chaosUrl = chaos.enabled() ? publicBaseUrl + "/admin/chaos" : null;
    }

    @GetMapping("/internal/stats")
    PaymockStats stats() {
        return new PaymockStats(chaosUrl, chaos.get().active(), webhooks());
    }

    private Map<String, Webhooks> webhooks() {
        Map<String, Webhooks> byMerchant = new HashMap<>();
        jdbc.sql("""
                        select p.merchant_code, count(*) filter (where d.status = 'SENT') as sent, count(*) as total
                        from webhook_delivery d join payment p on p.id = d.payment_id
                        where d.created_at >= ? and d.status <> 'PENDING' group by p.merchant_code""")
                .param(Sql.ts(clock.instant().minus(Duration.ofHours(24))))
                .query(rs -> {
                    byMerchant.put(rs.getString("merchant_code"), new Webhooks(rs.getLong("sent"), rs.getLong("total")));
                });
        return byMerchant;
    }
}
