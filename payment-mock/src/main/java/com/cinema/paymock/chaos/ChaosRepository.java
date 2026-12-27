package com.cinema.paymock.chaos;

import com.cinema.common.web.ApiException;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ChaosRepository {

    /** Trễ quá lớn thì giờ hẹn gửi vượt khoảng thời gian DB lưu được và mọi lần trả tiền lỗi. */
    private static final long MAX_DELAY_MS = Duration.ofDays(1).toMillis();
    private static final RowMapper<ChaosConfig> ROW = (rs, i) -> new ChaosConfig(rs.getLong("webhook_delay_ms"), rs.getInt("failure_rate_pct"),
            rs.getInt("duplicate_count"), rs.getBoolean("drop_webhook"), rs.getBoolean("out_of_order"), rs.getBoolean("bad_signature"));

    private final JdbcClient jdbc;
    private final boolean enabled;

    public ChaosRepository(JdbcClient jdbc, @Value("${paymock.chaos-enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    /** Công tắc trong cấu hình triển khai: tắt thì sự cố còn lưu trong DB cũng không có tác dụng. */
    public boolean enabled() {
        return enabled;
    }

    public ChaosConfig get() {
        return enabled ? jdbc.sql("select * from chaos_config where id = 1").query(ROW).single() : ChaosConfig.OFF;
    }

    public ChaosConfig save(ChaosConfig c) {
        return patch(new ChaosConfig.Patch(c.webhookDelayMs(), c.failureRatePct(), c.duplicateCount(), c.dropWebhook(), c.outOfOrder(),
                c.badSignature()));
    }

    /** Gộp trong một câu update, không đọc rồi ghi: hai người cùng sửa hai nút thì không đè nhau. */
    public ChaosConfig patch(ChaosConfig.Patch p) {
        if (outside(p.webhookDelayMs(), MAX_DELAY_MS) || outside(p.failureRatePct(), 100) || outside(p.duplicateCount(), 10)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Cấu hình sự cố không hợp lệ", Map.of());
        }
        return jdbc.sql("""
                update chaos_config set webhook_delay_ms = coalesce(?::bigint, webhook_delay_ms), failure_rate_pct = coalesce(?::int, failure_rate_pct),
                                        duplicate_count = coalesce(?::int, duplicate_count), drop_webhook = coalesce(?::boolean, drop_webhook),
                                        out_of_order = coalesce(?::boolean, out_of_order), bad_signature = coalesce(?::boolean, bad_signature)
                where id = 1 returning *""")
                .params(p.webhookDelayMs(), p.failureRatePct(), p.duplicateCount(), p.dropWebhook(), p.outOfOrder(), p.badSignature())
                .query(ROW).single();
    }

    private static boolean outside(Number value, long max) {
        return value != null && (value.longValue() < 0 || value.longValue() > max);
    }
}
