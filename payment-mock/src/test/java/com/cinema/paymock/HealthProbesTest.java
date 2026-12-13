package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.paymock.support.PaymockTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Readiness không gồm DB: DB dùng chung cho mọi pod, rút pod khi pool bận hay DB mất chỉ làm sập cả Service (E1). */
class HealthProbesTest extends PaymockTestBase {

    @Test
    void readinessDoesNotIncludeDatabase() {
        var r = http.get("/actuator/health/readiness", Map.of());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("components").has("db")).isFalse();
    }
}
