package com.cinema.paymock.support;

import com.cinema.common.crypto.Hmac;
import com.cinema.paymock.webhook.WebhookDispatcher;
import com.cinema.testsupport.CinemaContainers;
import com.cinema.testsupport.MutableClock;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CinemaContainers.class, PaymockTestConfig.class})
public abstract class PaymockTestBase {

    protected static final JsonMapper JSON = JsonMapper.builder().build();
    protected static WebhookReceiver receiver;

    @Value("${local.server.port}")
    protected int port;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected WebhookDispatcher dispatcher;

    protected TestHttp http;
    protected String merchant;
    protected String secret;

    @BeforeAll
    static void startReceiver() throws Exception {
        receiver = new WebhookReceiver();
    }

    @AfterAll
    static void stopReceiver() {
        receiver.close();
    }

    @BeforeEach
    void setUpBase() {
        http = new TestHttp(port);
        clock.setInstant(Instant.now());
        receiver.clear();
        OwnerSql.update("update paymock.webhook_delivery set status = 'DROPPED' where status = 'PENDING'");
        merchant = "M" + Long.toString(ThreadLocalRandom.current().nextLong(1L << 40), 36).toUpperCase();
        secret = "secret-" + merchant;
        putMerchant("Rạp Mây Xanh", secret);
        chaos(0, 0, 0, false, false, false);
    }

    protected Map<String, String> admin() {
        return Map.of("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString("admin:admin-test".getBytes()));
    }

    /** Ghi thẳng DB: chạy được cả khi công tắc nút vặn đang tắt. */
    protected void chaos(long delayMs, int failureRatePct, int duplicateCount, boolean drop, boolean outOfOrder, boolean badSignature) {
        OwnerSql.update("""
                        update paymock.chaos_config set webhook_delay_ms = ?, failure_rate_pct = ?, duplicate_count = ?, drop_webhook = ?,
                                                        out_of_order = ?, bad_signature = ? where id = 1""",
                delayMs, failureRatePct, duplicateCount, drop, outOfOrder, badSignature);
    }

    protected Map<String, String> internal() {
        return Map.of("X-Internal-Token", "test-internal-token");
    }

    protected void putMerchant(String name, String newSecret) {
        var r = http.put("/internal/merchants/" + merchant, Map.of("name", name, "secret", newSecret), internal());
        if (r.status() != 204) {
            throw new IllegalStateException("tạo merchant lỗi " + r.status());
        }
    }

    protected String createBody(long amount) {
        return createBody(amount, null, null);
    }

    /** orderCode/description null thì bỏ khoá (như booking-service trước bản 4b). */
    protected String createBody(long amount, String orderCode, String description) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (orderCode != null) {
            body.put("orderCode", orderCode);
        }
        if (description != null) {
            body.put("description", description);
        }
        body.put("merchantCode", merchant);
        body.put("orderRef", java.util.UUID.randomUUID().toString());
        body.put("amount", amount);
        body.put("returnUrl", "http://rap.localhost:4200/orders/x");
        body.put("ipnUrl", receiver.url());
        body.put("expiresInSeconds", 900);
        return JSON.writeValueAsString(body);
    }

    protected TestResponse create() {
        return create(createBody(170_000));
    }

    protected TestResponse create(String body) {
        return http.post("/api/payments", body, Map.of("X-Signature", Hmac.sign(secret, body)));
    }

    protected TestResponse simulate(String paymentId, String result) {
        return http.post("/api/payments/" + paymentId + "/simulate?result=" + result, null, Map.of());
    }

    protected Map<String, String> signed(String paymentId) {
        return Map.of("X-Merchant-Code", merchant, "X-Signature", Hmac.sign(secret, paymentId));
    }

    /** Chạy dispatcher cho tới khi không còn việc đến hạn ở thời điểm hiện tại của clock. */
    protected void drain() {
        for (int i = 0; i < 20; i++) {
            if (dispatcher.tick() == 0) {
                return;
            }
        }
    }
}
