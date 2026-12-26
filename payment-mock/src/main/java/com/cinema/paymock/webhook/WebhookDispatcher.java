package com.cinema.paymock.webhook;

import com.cinema.common.crypto.Hmac;
import com.cinema.common.db.Sql;
import com.cinema.paymock.chaos.ChaosRepository;
import com.cinema.paymock.merchant.MerchantRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Giao webhook đến hạn; nhiều bản chạy song song nhờ FOR UPDATE SKIP LOCKED. Thử lại sau 1s, 5s, 30s, 2m, 10m. */
@Component
public class WebhookDispatcher {

    static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(30),
            Duration.ofMinutes(2), Duration.ofMinutes(10));
    static final int MAX_ATTEMPTS = BACKOFF.size() + 1;
    /** Đầu cột {@code signature} của bản cố tình ký sai; bản thường thì ký lại lúc gửi, không dùng cột này. */
    static final String BAD_SIGNATURE = "bad-";

    private record Delivery(UUID id, String payload, String signature, int attempt, String ipnUrl, String merchantCode, String paymentStatus) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final WebhookClient client;
    private final MerchantRepository merchants;
    private final ChaosRepository chaos;
    private final JsonMapper json;

    WebhookDispatcher(JdbcClient jdbc, Clock clock, PlatformTransactionManager txManager, WebhookClient client, MerchantRepository merchants,
                      ChaosRepository chaos, JsonMapper json) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.client = client;
        this.merchants = merchants;
        this.chaos = chaos;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${paymock.dispatcher.interval:1s}")
    public void scheduled() {
        tick();
    }

    /** Giao các webhook đến hạn; trả về số bản đã xử lý. */
    public int tick() {
        // Tắt nút vặn thì bản đang bị hẹn trễ (chưa gửi lần nào) đến hạn ngay.
        String due = chaos.enabled() ? "d.next_attempt_at <= ?" : "(d.attempt = 0 or d.next_attempt_at <= ?)";
        Integer n = tx.execute(s -> {
            List<Delivery> batch = jdbc.sql("""
                            select d.id, d.payload, d.signature, d.attempt, p.ipn_url, p.merchant_code, p.status as payment_status
                            from webhook_delivery d join payment p on p.id = d.payment_id
                            where d.status = 'PENDING' and %s
                            order by d.next_attempt_at, d.created_at limit 20 for update of d skip locked""".formatted(due))
                    .param(Sql.ts(clock.instant()))
                    .query((rs, i) -> new Delivery(rs.getObject("id", UUID.class), rs.getString("payload"), rs.getString("signature"),
                            rs.getInt("attempt"), rs.getString("ipn_url"), rs.getString("merchant_code"), rs.getString("payment_status")))
                    .list();
            batch.forEach(this::deliver);
            return batch.size();
        });
        return n == null ? 0 : n;
    }

    private void deliver(Delivery d) {
        if (!chaos.enabled() && isFakeFailure(d)) {
            jdbc.sql("update webhook_delivery set status = 'DROPPED' where id = ?").param(d.id()).update();
            return;
        }
        Instant at = clock.instant();
        var reply = client.post(d.ipnUrl(), d.payload(), signature(d));
        int attempt = d.attempt() + 1;
        boolean sent = reply.status() != null && reply.status() / 100 == 2;
        String status = sent ? "SENT" : attempt >= MAX_ATTEMPTS ? "FAILED" : "PENDING";
        String error = sent ? null : reply.status() == null ? reply.result() : "HTTP " + reply.status();
        Instant next = status.equals("PENDING") ? at.plus(BACKOFF.get(attempt - 1)) : null;
        jdbc.sql("""
                        update webhook_delivery set status = ?, attempt = ?, last_error = ?, tries = tries || ?::jsonb,
                                                    next_attempt_at = coalesce(?::timestamptz, next_attempt_at) where id = ?""")
                .params(status, attempt, error, json.writeValueAsString(List.of(new WebhookTry(at, reply.status(), reply.result()))),
                        Sql.ts(next), d.id())
                .update();
    }

    /** Đọc khóa ngay lúc gửi: rạp vừa tạo lại khóa thì bản đang chờ vẫn hợp lệ. */
    private String signature(Delivery d) {
        if (chaos.enabled() && d.signature().startsWith(BAD_SIGNATURE)) {
            return d.signature();
        }
        return Hmac.sign(merchants.find(d.merchantCode()).orElseThrow().secret(), d.payload());
    }

    /** Bản FAILED giả của nút "gửi sai thứ tự": giao dịch thật không thất bại. */
    private boolean isFakeFailure(Delivery d) {
        return !d.paymentStatus().equals("FAILED") && json.readTree(d.payload()).path("status").asString("").equals("FAILED");
    }
}
