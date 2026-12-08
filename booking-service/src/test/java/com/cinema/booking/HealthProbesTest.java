package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.CinemaContainers;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Readiness gồm DB nhưng không gồm Redis: mất Redis không được rút pod khỏi Service (spec §5, E9). */
class HealthProbesTest extends BookingTestBase {

    @Test
    void readinessIncludesDatabaseButNotRedis() {
        var r = http.get("/actuator/health/readiness", Map.of());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("components").path("db").path("status").asString()).isEqualTo("UP");
        assertThat(r.body().path("components").has("redis")).isFalse();
    }

    @Test
    void readinessStaysUpWhileRedisIsFrozen() throws Exception {
        var docker = CinemaContainers.REDIS.getDockerClient();
        String id = CinemaContainers.REDIS.getContainerId();
        docker.pauseContainerCmd(id).exec();
        try {
            var r = http.get("/actuator/health/readiness", Map.of());
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.body().path("status").asString()).isEqualTo("UP");
        } finally {
            docker.unpauseContainerCmd(id).exec();
            Thread.sleep(1_500); // chờ cầu dao Redis đóng lại cho các test sau
        }
    }
}
