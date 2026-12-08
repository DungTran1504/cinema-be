package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SeatChangePublishTest extends BookingTestBase {

    @Autowired
    RedisConnectionFactory redis;

    RedisMessageListenerContainer container;
    final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();

    private void subscribe(String channel) throws Exception {
        container = new RedisMessageListenerContainer();
        container.setConnectionFactory(redis);
        var json = JsonMapper.builder().build();
        container.addMessageListener((m, p) -> messages.add(json.readTree(m.getBody())), new ChannelTopic(channel));
        container.afterPropertiesSet();
        container.start();
        Thread.sleep(300);
    }

    @AfterEach
    void stop() throws Exception {
        if (container != null) {
            container.stop();
            container.destroy();
        }
    }

    @Test
    void holdPublishesDeltaWithIncrementedVersion() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 6);
        subscribe("seat:" + st.showtimeId());
        holdOnline(t, st, st.seat(1));
        JsonNode msg = messages.poll(5, TimeUnit.SECONDS);
        assertThat(msg).isNotNull();
        assertThat(msg.path("version").asLong()).isEqualTo(1L);
        assertThat(msg.path("showtimeId").asString()).isEqualTo(st.showtimeId().toString());
        assertThat(msg.path("changes").get(0).path("seatId").asString()).isEqualTo(st.seat(1).toString());
        assertThat(msg.path("changes").get(0).path("status").asString()).isEqualTo("HELD");
        assertThat(msg.path("changes").get(0).path("heldBy").asString()).isEqualTo("ONLINE");
    }

    @Test
    void rolledBackHoldPublishesNothing() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 6);
        subscribe("seat:" + st.showtimeId());
        holdOnline(t, st, st.seat(1));
        holdOnline(t, st, st.seat(1));
        assertThat(messages.poll(5, TimeUnit.SECONDS)).isNotNull();
        assertThat(messages.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void deltaCarriesPublishedAt() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 6);
        subscribe("seat:" + st.showtimeId());
        long before = System.currentTimeMillis();
        holdOnline(t, st, st.seat(1));
        JsonNode msg = messages.poll(5, TimeUnit.SECONDS);
        long after = System.currentTimeMillis();
        assertThat(msg).isNotNull();
        assertThat(msg.path("publishedAt").asLong()).isBetween(before, after);
    }
}
