package com.cinema.paymock.webhook;

import com.cinema.common.db.Sql;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Giao dịch mới nhất kèm từng lần gửi webhook, cho trang nút vặn sự cố. */
@Component
public class RecentPayments {

    /** {@code finishedAt} là lúc khách trả xong (hoặc hủy, thất bại), trống khi còn PENDING. */
    public record RecentPayment(String id, Instant createdAt, Instant finishedAt, String merchantName, String orderCode, long amount,
                                String status, List<Delivery> deliveries) {
    }

    public record Delivery(String status, Instant nextAttemptAt, boolean badSignature, List<WebhookTry> tries) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;

    RecentPayments(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public List<RecentPayment> latest() {
        Map<String, RecentPayment> payments = new LinkedHashMap<>();
        // Không lấy updated_at làm finishedAt: hoàn tiền cũng sửa cột đó. Webhook luôn được xếp hàng đúng lúc giao dịch xong.
        jdbc.sql("""
                        select p.id, p.created_at, m.name, p.order_code, p.amount, p.status,
                               (select min(d.created_at) from webhook_delivery d where d.payment_id = p.id) as finished_at
                        from payment p join merchant m on m.code = p.merchant_code order by p.created_at desc, p.id limit 20""")
                .query((rs, i) -> new RecentPayment(rs.getString("id"), Sql.instant(rs, "created_at"), Sql.instant(rs, "finished_at"),
                        rs.getString("name"), rs.getString("order_code"), rs.getLong("amount"), rs.getString("status"), new ArrayList<>()))
                .list().forEach(p -> payments.put(p.id(), p));
        jdbc.sql("select payment_id, status, next_attempt_at, signature, tries from webhook_delivery where payment_id = any(?) order by created_at, id")
                .param(payments.keySet().toArray(String[]::new))
                .query(rs -> {
                    payments.get(rs.getString("payment_id")).deliveries().add(new Delivery(rs.getString("status"),
                            Sql.instant(rs, "next_attempt_at"), rs.getString("signature").startsWith(WebhookDispatcher.BAD_SIGNATURE),
                            List.of(json.readValue(rs.getString("tries"), WebhookTry[].class))));
                });
        return List.copyOf(payments.values());
    }
}
