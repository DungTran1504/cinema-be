package com.cinema.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.realtime.support.RealtimeTestConfig;
import com.cinema.testsupport.CinemaContainers;
import com.cinema.testsupport.TestHttp;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Gateway không có DB; readiness không được phụ thuộc Redis (spec §5, E9). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CinemaContainers.class, RealtimeTestConfig.class})
class HealthProbesTest {

    @Value("${local.server.port}")
    int port;

    @Test
    void readinessDoesNotDependOnRedis() {
        var r = new TestHttp(port).get("/actuator/health/readiness", Map.of());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("status").asString()).isEqualTo("UP");
        assertThat(r.body().path("components").path("readinessState").path("status").asString()).isEqualTo("UP");
        assertThat(r.body().path("components").has("redis")).isFalse();
    }
}
