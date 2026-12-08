package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Readiness cho k8s phải gồm kết nối DB (spec §13). */
class HealthProbesTest extends CoreTestBase {

    @Test
    void readinessIncludesDatabase() {
        var r = http.get("/actuator/health/readiness", Map.of());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("components").path("db").path("status").asString()).isEqualTo("UP");
    }
}
