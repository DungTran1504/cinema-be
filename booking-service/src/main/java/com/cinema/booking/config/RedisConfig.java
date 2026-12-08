package com.cinema.booking.config;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import java.time.Duration;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientConfigurationBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedisConfig {

    /** Mất kết nối thì từ chối lệnh ngay thay vì xếp hàng chờ; mọi lệnh tối đa 500 ms. */
    @Bean
    LettuceClientConfigurationBuilderCustomizer failFastRedis() {
        Duration timeout = Duration.ofMillis(500);
        return builder -> builder.commandTimeout(timeout).clientOptions(ClientOptions.builder()
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .autoReconnect(true)
                .socketOptions(SocketOptions.builder().connectTimeout(timeout).build())
                .timeoutOptions(TimeoutOptions.enabled(timeout))
                .build());
    }
}
