package com.cinema.realtime;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.socket.WebSocketSession;

/** Phiên nào đang theo dõi suất nào. Khóa theo session id (phiên được bọc decorator nên không so bằng equals). */
public class SubscriptionRegistry {

    private final int maxPerSession;
    private final Map<UUID, Map<String, Subscription>> byShowtime = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> bySession = new ConcurrentHashMap<>();

    public SubscriptionRegistry(int maxPerSession) {
        this.maxPerSession = maxPerSession;
    }

    /** Đăng ký mới (đang chờ ảnh chụp); trả null nếu vượt giới hạn suất mỗi phiên. */
    public Subscription subscribe(WebSocketSession session, UUID showtimeId) {
        Set<UUID> mine = bySession.computeIfAbsent(session.getId(), k -> ConcurrentHashMap.newKeySet());
        if (!mine.contains(showtimeId) && mine.size() >= maxPerSession) {
            return null;
        }
        mine.add(showtimeId);
        Subscription sub = new Subscription(session);
        byShowtime.computeIfAbsent(showtimeId, k -> new ConcurrentHashMap<>()).put(session.getId(), sub);
        return sub;
    }

    public void unsubscribe(String sessionId, UUID showtimeId) {
        Set<UUID> mine = bySession.get(sessionId);
        if (mine != null) {
            mine.remove(showtimeId);
        }
        byShowtime.computeIfPresent(showtimeId, (k, sessions) -> {
            sessions.remove(sessionId);
            return sessions.isEmpty() ? null : sessions;
        });
    }

    public void remove(String sessionId) {
        Set<UUID> mine = bySession.remove(sessionId);
        if (mine != null) {
            mine.forEach(id -> unsubscribe(sessionId, id));
        }
    }

    public Collection<WebSocketSession> sessionsOf(UUID showtimeId) {
        return subscriptionsOf(showtimeId).stream().map(Subscription::session).toList();
    }

    Collection<Subscription> subscriptionsOf(UUID showtimeId) {
        Map<String, Subscription> subs = byShowtime.get(showtimeId);
        return subs == null ? List.of() : subs.values();
    }
}
