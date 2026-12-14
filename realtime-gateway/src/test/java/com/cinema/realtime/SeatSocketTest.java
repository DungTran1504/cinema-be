package com.cinema.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.realtime.support.FakeSnapshotClient;
import com.cinema.realtime.support.RealtimeTestConfig;
import com.cinema.realtime.support.WsClient;
import com.cinema.testsupport.CinemaContainers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({CinemaContainers.class, RealtimeTestConfig.class})
class SeatSocketTest {

    @Value("${local.server.port}")
    int port;

    @Autowired
    FakeSnapshotClient snapshots;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    GracefulReconnect gracefulReconnect;

    @Autowired
    SubscriptionRegistry registry;

    UUID st1;
    UUID st2;

    @BeforeEach
    void setUp() {
        st1 = UUID.randomUUID();
        st2 = UUID.randomUUID();
        snapshots.put(st1, 4);
        snapshots.put(st2, 9);
    }

    private static String delta(UUID st, long version) {
        return "{\"showtimeId\":\"" + st + "\",\"version\":" + version + ",\"changes\":[{\"seatId\":\"" + UUID.randomUUID()
                + "\",\"status\":\"HELD\",\"heldBy\":\"ONLINE\"}]}";
    }

    @Test
    void subscribeReceivesSnapshotFirst() throws Exception {
        try (var c = new WsClient(port)) {
            c.subscribe(st1);
            var m = c.next();
            assertThat(m.path("type").asString()).isEqualTo("snapshot");
            assertThat(m.path("version").asLong()).isEqualTo(4L);
            assertThat(m.path("seats").size()).isEqualTo(1);
        }
    }

    @Test
    void redisDeltaReachesOnlySubscribersOfThatShowtime() throws Exception {
        try (var a = new WsClient(port); var b = new WsClient(port)) {
            a.subscribe(st1);
            b.subscribe(st2);
            a.next();
            b.next();
            redis.convertAndSend("seat:" + st1, delta(st1, 5));
            var m = a.next();
            assertThat(m.path("type").asString()).isEqualTo("delta");
            assertThat(m.path("version").asLong()).isEqualTo(5L);
            assertThat(m.path("changes").get(0).path("status").asString()).isEqualTo("HELD");
            assertThat(b.poll(500)).isNull();
        }
    }

    @Test
    void unsubscribeStopsDeltas() throws Exception {
        try (var c = new WsClient(port)) {
            c.subscribe(st1);
            c.next();
            c.send("{\"type\":\"unsubscribe\",\"showtimeId\":\"" + st1 + "\"}");
            Thread.sleep(200);
            redis.convertAndSend("seat:" + st1, delta(st1, 6));
            assertThat(c.poll(500)).isNull();
        }
    }

    @Test
    void closedSessionIsRemovedFromRegistry() throws Exception {
        var c = new WsClient(port);
        c.subscribe(st1);
        c.next();
        assertThat(registry.sessionsOf(st1)).hasSize(1);
        c.close();
        for (int i = 0; i < 50 && !registry.sessionsOf(st1).isEmpty(); i++) {
            Thread.sleep(50);
        }
        assertThat(registry.sessionsOf(st1)).isEmpty();
    }

    @Test
    void floodingMessagesGetsRateLimitedAndClosed() throws Exception {
        try (var c = new WsClient(port)) {
            for (int i = 0; i < 40; i++) {
                c.send("{\"type\":\"ping\"}");
            }
            String lastCode = null;
            for (var m = c.next(); m != null; m = c.poll(500)) {
                if ("error".equals(m.path("type").asString())) {
                    lastCode = m.path("code").asString();
                }
            }
            assertThat(lastCode).isEqualTo("RATE_LIMITED");
            assertThat(c.closeStatus().getCode()).isEqualTo(1008);
        }
    }

    @Test
    void sixthSubscriptionRejected() throws Exception {
        try (var c = new WsClient(port)) {
            for (int i = 0; i < 5; i++) {
                UUID id = UUID.randomUUID();
                snapshots.put(id, 1);
                c.subscribe(id);
                assertThat(c.next().path("type").asString()).isEqualTo("snapshot");
            }
            UUID sixth = UUID.randomUUID();
            snapshots.put(sixth, 1);
            c.subscribe(sixth);
            var m = c.next();
            assertThat(m.path("type").asString()).isEqualTo("error");
            assertThat(m.path("code").asString()).isEqualTo("TOO_MANY_SUBSCRIPTIONS");
        }
    }

    @Test
    void unknownShowtimeGivesNotFound() throws Exception {
        try (var c = new WsClient(port)) {
            c.subscribe(UUID.randomUUID());
            var m = c.next();
            assertThat(m.path("type").asString()).isEqualTo("error");
            assertThat(m.path("code").asString()).isEqualTo("NOT_FOUND");
        }
    }

    @Test
    void pingGetsPongAndGarbageGetsBadMessage() throws Exception {
        try (var c = new WsClient(port)) {
            c.send("{\"type\":\"ping\"}");
            assertThat(c.next().path("type").asString()).isEqualTo("pong");
            c.send("khong-phai-json");
            assertThat(c.next().path("code").asString()).isEqualTo("BAD_MESSAGE");
        }
    }

    @Test
    @DirtiesContext
    void shutdownSendsReconnectThenCloses1012() throws Exception {
        // Client của Tomcat coi 1012 là mã lạ; client JDK (giống trình duyệt) nhận đúng.
        var texts = new java.util.concurrent.LinkedBlockingQueue<String>();
        var closeCode = new java.util.concurrent.CompletableFuture<Integer>();
        var ws = java.net.http.HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(java.net.URI.create("ws://localhost:" + port + "/ws"), new java.net.http.WebSocket.Listener() {
                    @Override
                    public java.util.concurrent.CompletionStage<?> onText(java.net.http.WebSocket w, CharSequence data, boolean last) {
                        texts.add(data.toString());
                        w.request(1);
                        return null;
                    }

                    @Override
                    public java.util.concurrent.CompletionStage<?> onClose(java.net.http.WebSocket w, int code, String reason) {
                        closeCode.complete(code);
                        return null;
                    }
                }).get(5, java.util.concurrent.TimeUnit.SECONDS);
        ws.sendText("{\"type\":\"subscribe\",\"showtimeId\":\"" + st1 + "\"}", true);
        assertThat(texts.poll(5, java.util.concurrent.TimeUnit.SECONDS)).contains("\"snapshot\"");
        gracefulReconnect.stop();
        assertThat(texts.poll(5, java.util.concurrent.TimeUnit.SECONDS)).contains("\"reconnect\"");
        assertThat(closeCode.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1012);
    }

    @Test
    void deltasDuringSnapshotFetchComeAfterSnapshotAndOldOnesAreDropped() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        snapshots.blockNext(st1, entered, release);
        try (var c = new WsClient(port)) {
            c.subscribe(st1);
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            redis.convertAndSend("seat:" + st1, delta(st1, 3));
            redis.convertAndSend("seat:" + st1, delta(st1, 5));
            Thread.sleep(300);
            release.countDown();
            assertThat(c.next().path("type").asString()).isEqualTo("snapshot");
            var d = c.next();
            assertThat(d.path("type").asString()).isEqualTo("delta");
            assertThat(d.path("version").asLong()).isEqualTo(5L);
            assertThat(c.poll(300)).isNull();
        }
    }

    @Test
    void failedHandshakesDoNotLeakConnectionSlots() throws Exception {
        var client = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build();
        for (int i = 0; i < 25; i++) {
            var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/ws")).GET().build();
            assertThat(client.send(req, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode()).isGreaterThanOrEqualTo(400);
        }
        try (var c = new WsClient(port)) {
            c.send("{\"type\":\"ping\"}");
            assertThat(c.next().path("type").asString()).isEqualTo("pong");
        }
    }

    @Autowired
    io.micrometer.core.instrument.MeterRegistry meters;

    @Test
    void deliveryLatencyIsRecorded() throws Exception {
        var timer = meters.timer("realtime.delivery.latency");
        long countBefore = timer.count();
        double totalBefore = timer.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS);
        try (var c = new WsClient(port)) {
            c.subscribe(st1);
            c.next();
            String msg = "{\"showtimeId\":\"" + st1 + "\",\"version\":5,\"publishedAt\":" + (System.currentTimeMillis() - 50)
                    + ",\"changes\":[]}";
            redis.convertAndSend("seat:" + st1, msg);
            assertThat(c.next().path("type").asString()).isEqualTo("delta");
        }
        // Listener ghi độ trễ sau khi gửi xong, nên client có thể nhận tin trước lúc ghi.
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
        while (timer.count() == countBefore && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(timer.count() - countBefore).isEqualTo(1);
        assertThat(timer.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS) - totalBefore).isGreaterThanOrEqualTo(50.0);
    }
}
