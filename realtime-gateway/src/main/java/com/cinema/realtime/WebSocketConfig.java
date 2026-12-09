package com.cinema.realtime;

import com.cinema.common.web.ClientIp;
import com.cinema.common.web.IpRanges;
import java.util.List;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration
@EnableWebSocket
@EnableScheduling
public class WebSocketConfig implements WebSocketConfigurer {

    private final SeatSocketHandler handler;
    private final ConnectionLimiter limiter;

    private final IpRanges trustedProxies;

    public WebSocketConfig(SeatSocketHandler handler, ConnectionLimiter limiter, IpRanges trustedProxies) {
        this.handler = handler;
        this.limiter = limiter;
        this.trustedProxies = trustedProxies;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws").addInterceptors(new LimitInterceptor(limiter, trustedProxies)).setAllowedOriginPatterns("*");
    }

    @Scheduled(fixedDelayString = "${realtime.ping-interval:25s}")
    void ping() {
        handler.pingAll();
    }

    @Configuration
    static class Beans {

        @Bean
        IpRanges trustedProxies(@Value("${cinema.trusted-proxies:}") List<String> cidrs) {
            return IpRanges.parse(cidrs.stream().allMatch(String::isBlank) ? IpRanges.PRIVATE : cidrs);
        }

        @Bean
        ConnectionLimiter connectionLimiter(@Value("${realtime.max-connections-per-ip:20}") int max) {
            return new ConnectionLimiter(max);
        }

        @Bean
        SubscriptionRegistry subscriptionRegistry(@Value("${realtime.max-subscriptions:5}") int max) {
            return new SubscriptionRegistry(max);
        }

        @Bean
        MessageRateLimiter messageRateLimiter(@Value("${realtime.max-messages-per-10s:30}") int max) {
            return new MessageRateLimiter(max, 10_000);
        }

        @Bean
        SeatSocketHandler seatSocketHandler(SubscriptionRegistry registry, SnapshotClient snapshots, ConnectionLimiter limiter,
                                            MeterRegistry metrics, MessageRateLimiter messageLimiter) {
            return new SeatSocketHandler(registry, snapshots, limiter, metrics, messageLimiter);
        }

        @Bean
        GracefulReconnect gracefulReconnect(SeatSocketHandler handler) {
            return new GracefulReconnect(handler::openSessions);
        }

        @Bean
        RedisMessageListenerContainer seatListenerContainer(RedisConnectionFactory factory, SeatSocketHandler handler, MeterRegistry metrics) {
            var container = new RedisMessageListenerContainer();
            container.setConnectionFactory(factory);
            container.addMessageListener(new RedisSeatListener(handler, metrics), new PatternTopic("seat:*"));
            return container;
        }

        @Bean
        SecurityFilterChain security(HttpSecurity http) throws Exception {
            http.csrf(AbstractHttpConfigurer::disable).authorizeHttpRequests(a -> a.anyRequest().permitAll());
            return http.build();
        }
    }

    /** Chặn sớm bắt tay khi IP đã đủ kết nối; slot chỉ được lấy khi kết nối mở thật (xem SeatSocketHandler). */
    static final class LimitInterceptor implements HandshakeInterceptor {

        private final ConnectionLimiter limiter;
        private final IpRanges trustedProxies;

        LimitInterceptor(ConnectionLimiter limiter, IpRanges trustedProxies) {
            this.limiter = limiter;
            this.trustedProxies = trustedProxies;
        }

        @Override
        public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler,
                                       Map<String, Object> attributes) {
            String remote = request.getRemoteAddress() == null ? "unknown" : request.getRemoteAddress().getAddress().getHostAddress();
            String ip = ClientIp.from(request.getHeaders()::getFirst, remote, trustedProxies);
            if (limiter.isFull(ip)) {
                response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                return false;
            }
            attributes.put(SeatSocketHandler.IP_ATTRIBUTE, ip);
            return true;
        }

        @Override
        public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Exception exception) {
        }
    }
}
