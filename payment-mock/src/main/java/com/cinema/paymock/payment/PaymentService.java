package com.cinema.paymock.payment;

import com.cinema.common.crypto.Hashes;
import com.cinema.common.crypto.Hmac;
import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import com.cinema.paymock.chaos.ChaosConfig;
import com.cinema.paymock.chaos.ChaosRepository;
import com.cinema.paymock.merchant.MerchantRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PaymentService {

    public record Payment(String id, String merchantCode, String merchantName, String orderRef, long amount, String status,
                          String returnUrl, String ipnUrl, Instant expiresAt, String orderCode, String description) {
    }

    public record CreateRequest(String merchantCode, String orderRef, Long amount, String returnUrl, String ipnUrl, Integer expiresInSeconds,
                                String orderCode, String description) {
    }

    private final JdbcClient jdbc;
    private final MerchantRepository merchants;
    private final ChaosRepository chaos;
    private final JsonMapper json;
    private final Clock clock;
    private final String publicBaseUrl;

    public PaymentService(JdbcClient jdbc, MerchantRepository merchants, ChaosRepository chaos, JsonMapper json, Clock clock,
                          @Value("${paymock.public-base-url}") String publicBaseUrl) {
        this.jdbc = jdbc;
        this.merchants = merchants;
        this.chaos = chaos;
        this.json = json;
        this.clock = clock;
        this.publicBaseUrl = publicBaseUrl;
    }

    @Transactional
    public Map<String, String> create(String rawBody, String signature) {
        CreateRequest r;
        try {
            r = json.readValue(rawBody, CreateRequest.class);
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Yêu cầu không đọc được");
        }
        var merchant = merchants.find(r.merchantCode()).orElseThrow(PaymentService::unauthorized);
        if (!Hmac.verify(merchant.secret(), rawBody, signature)) {
            throw unauthorized();
        }
        if (r.amount() == null || r.amount() <= 0 || r.returnUrl() == null || r.ipnUrl() == null || r.orderRef() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thiếu thông tin thanh toán");
        }
        if ((r.orderCode() != null && r.orderCode().length() > 32) || (r.description() != null && r.description().length() > 200)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mã đơn tối đa 32 ký tự, nội dung tối đa 200 ký tự");
        }
        String id = "PM" + Hashes.randomCode("0123456789ABCDEF", 16);
        Instant now = clock.instant();
        int ttl = r.expiresInSeconds() == null ? 900 : r.expiresInSeconds();
        jdbc.sql("""
                insert into payment (id, merchant_code, order_ref, amount, status, return_url, ipn_url, expires_at, created_at, updated_at,
                                     order_code, description)
                values (?, ?, ?, ?, 'PENDING', ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, merchant.code(), r.orderRef(), r.amount(), r.returnUrl(), r.ipnUrl(), Sql.ts(now.plusSeconds(ttl)), Sql.ts(now),
                        Sql.ts(now), r.orderCode(), r.description())
                .update();
        return Map.of("paymentId", id, "payUrl", publicBaseUrl + "/pay/" + id);
    }

    public Payment getSigned(String id, String merchantCode, String signature) {
        Payment p = find(id).orElseThrow(PaymentService::notFound);
        var merchant = merchants.find(p.merchantCode()).orElseThrow(PaymentService::unauthorized);
        if (!p.merchantCode().equals(merchantCode) || !Hmac.verify(merchant.secret(), id, signature)) {
            throw unauthorized();
        }
        return p;
    }

    @Transactional
    public String refund(String id, String merchantCode, String signature) {
        Payment p = getSigned(id, merchantCode, signature);
        if (p.status().equals("REFUNDED")) {
            return "REFUNDED";
        }
        if (!p.status().equals("SUCCESS")) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_REFUNDABLE", "Chỉ hoàn được giao dịch thành công");
        }
        jdbc.sql("update payment set status = 'REFUNDED', updated_at = ? where id = ?").params(Sql.ts(clock.instant()), id).update();
        return "REFUNDED";
    }

    /** Merchant hủy giao dịch đang chờ; đã xong thì giữ nguyên và trả trạng thái hiện tại. */
    public String cancelSigned(String id, String merchantCode, String signature) {
        getSigned(id, merchantCode, signature);
        return complete(id, "cancel").status();
    }

    /** Khách bấm (hoặc k6 giả lập) kết quả. Lặp lại thì giữ nguyên kết quả đầu. */
    @Transactional
    public Payment complete(String id, String action) {
        jdbc.sql("select id from payment where id = ? for update").param(id).query(String.class).optional().orElseThrow(PaymentService::notFound);
        Payment p = find(id).orElseThrow();
        if (!p.status().equals("PENDING")) {
            return p;
        }
        ChaosConfig c = chaos.get();
        Instant now = clock.instant();
        String status = switch (action) {
            case "success" -> now.isAfter(p.expiresAt()) || ThreadLocalRandom.current().nextInt(100) < c.failureRatePct() ? "FAILED" : "SUCCESS";
            case "fail" -> "FAILED";
            case "cancel" -> "CANCELLED";
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Hành động không hợp lệ");
        };
        jdbc.sql("update payment set status = ?, updated_at = ? where id = ?").params(status, Sql.ts(now), id).update();
        enqueueWebhooks(p, status, c, now);
        return find(id).orElseThrow();
    }

    public Optional<Payment> find(String id) {
        return jdbc.sql("select p.*, m.name as merchant_name from payment p join merchant m on m.code = p.merchant_code where p.id = ?").param(id)
                .query((rs, i) -> new Payment(rs.getString("id"), rs.getString("merchant_code"), rs.getString("merchant_name"),
                        rs.getString("order_ref"), rs.getLong("amount"), rs.getString("status"), rs.getString("return_url"),
                        rs.getString("ipn_url"), Sql.instant(rs, "expires_at"), rs.getString("order_code"), rs.getString("description")))
                .optional();
    }

    public String returnSignature(Payment p) {
        String secret = merchants.find(p.merchantCode()).orElseThrow().secret();
        return Hmac.sign(secret, p.id() + "|" + p.status());
    }

    private void enqueueWebhooks(Payment p, String status, ChaosConfig c, Instant now) {
        String secret = merchants.find(p.merchantCode()).orElseThrow().secret();
        Instant at = now.plusMillis(c.webhookDelayMs());
        String deliveryStatus = c.dropWebhook() ? "DROPPED" : "PENDING";
        String eventId = UUID.randomUUID().toString();
        String payload = payload(eventId, p, status, now);
        for (int i = 0; i <= c.duplicateCount(); i++) {
            insertDelivery(p.id(), eventId, payload, sign(secret, payload, c), at, deliveryStatus, now);
        }
        if (c.outOfOrder() && status.equals("SUCCESS") && !c.dropWebhook()) {
            String staleId = UUID.randomUUID().toString();
            String stale = payload(staleId, p, "FAILED", now.minusSeconds(1));
            insertDelivery(p.id(), staleId, stale, sign(secret, stale, c), at.plusSeconds(1), "PENDING", now);
        }
    }

    private String payload(String eventId, Payment p, String status, Instant occurredAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("paymentId", p.id());
        body.put("merchantCode", p.merchantCode());
        body.put("orderRef", p.orderRef());
        body.put("status", status);
        body.put("amount", p.amount());
        body.put("occurredAt", occurredAt.toString());
        return json.writeValueAsString(body);
    }

    private static String sign(String secret, String payload, ChaosConfig c) {
        return c.badSignature() ? "bad-" + Hashes.randomToken() : Hmac.sign(secret, payload);
    }

    private void insertDelivery(String paymentId, String eventId, String payload, String signature, Instant at, String status, Instant now) {
        jdbc.sql("""
                insert into webhook_delivery (id, payment_id, event_id, payload, signature, next_attempt_at, status, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), paymentId, eventId, payload, signature, Sql.ts(at), status, Sql.ts(now)).update();
    }

    private static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Sai chữ ký hoặc merchant");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy giao dịch");
    }
}
