package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.CinemaContainers;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Readiness không gồm DB lẫn Redis: đều dùng chung cho mọi pod, rút pod khi chúng bận hay mất chỉ làm sập cả Service
 * (E1: pool DB cạn ⇒ cả 2 pod rút ⇒ 503; spec §5, E9).
 */
class HealthProbesTest extends BookingTestBase {

    @Autowired
    DataSource dataSource;

    @Test
    void readinessDoesNotIncludeDatabaseOrRedis() {
        var r = http.get("/actuator/health/readiness", Map.of());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().path("components").has("db")).isFalse();
        assertThat(r.body().path("components").has("redis")).isFalse();
    }

    @Test
    void readinessStaysUpWhileDbPoolIsExhausted() throws Exception {
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        var held = new ArrayList<Connection>();
        try {
            for (int i = 0; i < pool.getMaximumPoolSize(); i++) {
                held.add(pool.getConnection());
            }
            long start = System.nanoTime();
            var r = http.get("/actuator/health/readiness", Map.of());
            assertThat(r.status()).isEqualTo(200);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
        } finally {
            for (Connection c : held) {
                c.close();
            }
        }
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
