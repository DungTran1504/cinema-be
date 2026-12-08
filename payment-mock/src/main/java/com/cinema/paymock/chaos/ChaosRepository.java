package com.cinema.paymock.chaos;

import com.cinema.common.web.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ChaosRepository {

    private final JdbcClient jdbc;

    public ChaosRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public ChaosConfig get() {
        return jdbc.sql("select * from chaos_config where id = 1")
                .query((rs, i) -> new ChaosConfig(rs.getLong("webhook_delay_ms"), rs.getInt("failure_rate_pct"), rs.getInt("duplicate_count"),
                        rs.getBoolean("drop_webhook"), rs.getBoolean("out_of_order"), rs.getBoolean("bad_signature")))
                .single();
    }

    public ChaosConfig save(ChaosConfig c) {
        if (c.webhookDelayMs() < 0 || c.failureRatePct() < 0 || c.failureRatePct() > 100 || c.duplicateCount() < 0 || c.duplicateCount() > 10) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Cấu hình sự cố không hợp lệ", Map.of());
        }
        jdbc.sql("""
                update chaos_config set webhook_delay_ms = ?, failure_rate_pct = ?, duplicate_count = ?, drop_webhook = ?,
                                        out_of_order = ?, bad_signature = ? where id = 1""")
                .params(c.webhookDelayMs(), c.failureRatePct(), c.duplicateCount(), c.dropWebhook(), c.outOfOrder(), c.badSignature())
                .update();
        return get();
    }
}
