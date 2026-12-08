package com.cinema.booking.support;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Nghe một kênh Redis trong test. */
public final class RedisSubscriber implements AutoCloseable {

    private final RedisMessageListenerContainer container = new RedisMessageListenerContainer();
    private final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();

    public RedisSubscriber(RedisConnectionFactory factory, String channel) throws InterruptedException {
        var json = JsonMapper.builder().build();
        container.setConnectionFactory(factory);
        container.addMessageListener((m, p) -> messages.add(json.readTree(m.getBody())), new ChannelTopic(channel));
        container.afterPropertiesSet();
        container.start();
        Thread.sleep(300);
    }

    public JsonNode next(long seconds) throws InterruptedException {
        return messages.poll(seconds, TimeUnit.SECONDS);
    }

    @Override
    public void close() throws Exception {
        container.stop();
        container.destroy();
    }
}
