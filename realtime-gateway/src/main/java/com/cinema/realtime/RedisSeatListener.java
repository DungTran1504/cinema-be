package com.cinema.realtime;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;

/** Nhận delta từ kênh seat:* (booking phát sau commit) và phát cho client đang theo dõi. */
public class RedisSeatListener implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RedisSeatListener.class);

    private final SeatSocketHandler handler;
    private final Timer fanout;
    private final Timer delivery;
    private final Counter clockSkew;

    public RedisSeatListener(SeatSocketHandler handler, MeterRegistry metrics) {
        this.handler = handler;
        this.fanout = metrics.timer("realtime.fanout");
        this.delivery = Timer.builder("realtime.delivery.latency").publishPercentileHistogram().register(metrics);
        this.clockSkew = metrics.counter("realtime.delivery.clock_skew");
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        try {
            UUID showtimeId = UUID.fromString(channel.substring("seat:".length()));
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            var node = Messages.JSON.readTree(body);
            long version = node.path("version").asLong();
            long publishedAt = node.path("publishedAt").asLong(0);
            String json = Messages.typed("delta", body);
            fanout.record(() -> handler.broadcast(showtimeId, version, json));
            if (publishedAt > 0) {
                // Độ trễ từ lúc booking phát sau commit tới lúc giao cho các phiên; âm = lệch đồng hồ giữa máy.
                long ms = System.currentTimeMillis() - publishedAt;
                if (ms < 0) {
                    clockSkew.increment();
                }
                delivery.record(Duration.ofMillis(Math.max(0, ms)));
            }
        } catch (RuntimeException e) {
            log.warn("Bỏ qua tin lỗi trên kênh {}: {}", channel, e.toString());
        }
    }
}
