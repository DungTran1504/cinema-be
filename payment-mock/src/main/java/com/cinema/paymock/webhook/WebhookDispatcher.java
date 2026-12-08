package com.cinema.paymock.webhook;

import com.cinema.common.db.Sql;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/** Giao webhook đến hạn; nhiều bản chạy song song nhờ FOR UPDATE SKIP LOCKED. Thử lại sau 1s, 5s, 30s, 2m, 10m. */
@Component
public class WebhookDispatcher {

    static final List<Duration> BACKOFF = List.of(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(30),
            Duration.ofMinutes(2), Duration.ofMinutes(10));
    static final int MAX_ATTEMPTS = BACKOFF.size() + 1;

    private record Delivery(UUID id, String payload, String signature, String ipnUrl, int attempt) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final RestClient client;

    public WebhookDispatcher(JdbcClient jdbc, Clock clock, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Scheduled(fixedDelayString = "${paymock.dispatcher.interval:1s}")
    public void scheduled() {
        tick();
    }

    /** Giao các webhook đến hạn; trả về số bản đã xử lý. */
    public int tick() {
        Integer n = tx.execute(s -> {
            Instant now = clock.instant();
            List<Delivery> due = jdbc.sql("""
                            select d.id, d.payload, d.signature, p.ipn_url, d.attempt from webhook_delivery d
                            join payment p on p.id = d.payment_id
                            where d.status = 'PENDING' and d.next_attempt_at <= ?
                            order by d.next_attempt_at, d.created_at limit 20 for update of d skip locked""")
                    .param(Sql.ts(now))
                    .query((rs, i) -> new Delivery(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5)))
                    .list();
            for (Delivery d : due) {
                deliver(d, now);
            }
            return due.size();
        });
        return n == null ? 0 : n;
    }

    private void deliver(Delivery d, Instant now) {
        int attempt = d.attempt() + 1;
        String error = null;
        try {
            var res = client.post().uri(d.ipnUrl()).contentType(MediaType.APPLICATION_JSON).header("X-Signature", d.signature())
                    .body(d.payload()).retrieve().toBodilessEntity();
            if (res.getStatusCode().is2xxSuccessful()) {
                jdbc.sql("update webhook_delivery set status = 'SENT', attempt = ?, last_error = null where id = ?").params(attempt, d.id()).update();
                return;
            }
            error = "HTTP " + res.getStatusCode().value();
        } catch (RuntimeException e) {
            error = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        if (attempt >= MAX_ATTEMPTS) {
            jdbc.sql("update webhook_delivery set status = 'FAILED', attempt = ?, last_error = ? where id = ?").params(attempt, error, d.id()).update();
        } else {
            jdbc.sql("update webhook_delivery set attempt = ?, last_error = ?, next_attempt_at = ? where id = ?")
                    .params(attempt, error, Sql.ts(now.plus(BACKOFF.get(attempt - 1))), d.id()).update();
        }
    }
}
