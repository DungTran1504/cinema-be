package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.CinemaContainers;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Redis treo (container bị pause) không được làm treo đường giữ ghế: spec §5 "mất Redis chỉ chậm realtime". */
class RedisOutageTest extends BookingTestBase {

    private HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return HttpClient.newHttpClient().send(b.timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void holdsAndSeatMapKeepWorkingWhileRedisIsFrozen() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 5);
        var docker = CinemaContainers.REDIS.getDockerClient();
        String id = CinemaContainers.REDIS.getContainerId();
        docker.pauseContainerCmd(id).exec();
        try {
            for (int i = 1; i <= 3; i++) {
                long start = System.nanoTime();
                var hold = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/booking/holds"))
                        .header("Content-Type", "application/json").header("X-Tenant", t.slug())
                        .POST(HttpRequest.BodyPublishers.ofString("{\"showtimeId\":\"" + st.showtimeId() + "\",\"seatIds\":[\"" + st.seat(i) + "\"]}")));
                assertThat(hold.statusCode()).isEqualTo(201);
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
            }
            long start = System.nanoTime();
            var map = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/booking/showtimes/" + st.showtimeId() + "/seats"))
                    .header("X-Tenant", t.slug()).GET());
            assertThat(map.statusCode()).isEqualTo(200);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        } finally {
            docker.unpauseContainerCmd(id).exec();
            Thread.sleep(1_500); // chờ cầu dao (1 giây trong test) đóng lại cho các test sau
        }
    }
}
