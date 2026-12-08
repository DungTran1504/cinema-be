package com.cinema.realtime;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;

/** Giao thức: subscribe/unsubscribe/ping từ client; snapshot/delta/pong/reconnect/error từ server. */
public class SeatSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(SeatSocketHandler.class);
    public static final String IP_ATTRIBUTE = "clientIp";
    private static final String SLOT_ATTRIBUTE = "connectionSlot";

    private final SubscriptionRegistry registry;
    private final SnapshotClient snapshots;
    private final ConnectionLimiter limiter;
    private final MeterRegistry metrics;
    private final MessageRateLimiter messageLimiter;
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public SeatSocketHandler(SubscriptionRegistry registry, SnapshotClient snapshots, ConnectionLimiter limiter, MeterRegistry metrics,
                             MessageRateLimiter messageLimiter) {
        this.registry = registry;
        this.snapshots = snapshots;
        this.limiter = limiter;
        this.metrics = metrics;
        this.messageLimiter = messageLimiter;
        metrics.gauge("realtime.connections", sessions, Map::size);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        // Lấy slot ở đây (không ở bắt tay) để bắt tay lỗi không làm rò slot.
        Object ip = session.getAttributes().get(IP_ATTRIBUTE);
        if (ip != null) {
            if (!limiter.tryAcquire(ip.toString())) {
                session.close(CloseStatus.POLICY_VIOLATION.withReason("TOO_MANY_CONNECTIONS"));
                return;
            }
            session.getAttributes().put(SLOT_ATTRIBUTE, Boolean.TRUE);
        }
        sessions.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5_000, 512 * 1024));
    }

    @Override
    protected void handleTextMessage(WebSocketSession raw, TextMessage message) {
        WebSocketSession session = sessions.getOrDefault(raw.getId(), raw);
        if (!messageLimiter.allow(raw.getId())) {
            send(session, Messages.error("RATE_LIMITED"));
            try {
                session.close(CloseStatus.POLICY_VIOLATION);
            } catch (IOException ignored) {
                // phiên đã đóng
            }
            return;
        }
        JsonNode msg;
        UUID showtimeId = null;
        String type;
        try {
            msg = Messages.JSON.readTree(message.getPayload());
            type = msg.path("type").asString("");
            if (msg.has("showtimeId")) {
                showtimeId = UUID.fromString(msg.path("showtimeId").asString());
            }
        } catch (RuntimeException e) {
            send(session, Messages.error("BAD_MESSAGE"));
            return;
        }
        switch (type) {
            case "subscribe" -> subscribe(session, showtimeId);
            case "unsubscribe" -> {
                if (showtimeId != null) {
                    registry.unsubscribe(session.getId(), showtimeId);
                }
            }
            case "ping" -> send(session, Messages.simple("pong"));
            default -> send(session, Messages.error("BAD_MESSAGE"));
        }
    }

    private void subscribe(WebSocketSession session, UUID showtimeId) {
        if (showtimeId == null) {
            send(session, Messages.error("BAD_MESSAGE"));
            return;
        }
        Subscription sub = registry.subscribe(session, showtimeId);
        if (sub == null) {
            send(session, Messages.error("TOO_MANY_SUBSCRIPTIONS"));
            return;
        }
        try {
            var snapshot = snapshots.snapshotJson(showtimeId);
            if (snapshot.isEmpty()) {
                registry.unsubscribe(session.getId(), showtimeId);
                send(session, Messages.error("NOT_FOUND"));
                return;
            }
            sub.snapshot(Messages.JSON.readTree(snapshot.get()).path("version").asLong(), Messages.typed("snapshot", snapshot.get()),
                    this::send);
        } catch (RuntimeException e) {
            log.warn("Lấy ảnh chụp suất {} lỗi: {}", showtimeId, e.toString());
            registry.unsubscribe(session.getId(), showtimeId);
            send(session, Messages.error("UNAVAILABLE"));
        }
    }

    /** Gửi delta tới mọi phiên đang theo dõi suất (phiên chưa nhận ảnh chụp thì đệm lại). */
    public void broadcast(UUID showtimeId, long version, String json) {
        for (Subscription s : registry.subscriptionsOf(showtimeId)) {
            s.delta(version, json, this::send);
        }
    }

    public void pingAll() {
        for (WebSocketSession s : sessions.values()) {
            try {
                s.sendMessage(new PingMessage());
            } catch (IOException | RuntimeException e) {
                log.debug("Ping lỗi phiên {}", s.getId());
            }
        }
    }

    public Collection<WebSocketSession> openSessions() {
        return sessions.values();
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
        registry.remove(session.getId());
        messageLimiter.forget(session.getId());
        Object ip = session.getAttributes().get(IP_ATTRIBUTE);
        if (ip != null && Boolean.TRUE.equals(session.getAttributes().get(SLOT_ATTRIBUTE))) {
            limiter.release(ip.toString());
        }
    }

    private void send(WebSocketSession session, String json) {
        try {
            if (session.isOpen()) {
                session.sendMessage(new TextMessage(json));
                metrics.counter("realtime.messages.sent").increment();
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Gửi tin lỗi phiên {}: {}", session.getId(), e.toString());
        }
    }
}
