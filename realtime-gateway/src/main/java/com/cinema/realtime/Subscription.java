package com.cinema.realtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import org.springframework.web.socket.WebSocketSession;

/** Một phiên theo dõi một suất: đệm delta tới khi gửi xong ảnh chụp, bỏ delta không mới hơn ảnh chụp. */
final class Subscription {

    private static final int MAX_PENDING = 1_000;

    private record Pending(long version, String json) {
    }

    private final WebSocketSession session;
    private final List<Pending> pending = new ArrayList<>();
    private Long snapshotVersion;

    Subscription(WebSocketSession session) {
        this.session = session;
    }

    WebSocketSession session() {
        return session;
    }

    synchronized void delta(long version, String json, BiConsumer<WebSocketSession, String> send) {
        if (snapshotVersion == null) {
            if (pending.size() < MAX_PENDING) {
                pending.add(new Pending(version, json));
            }
        } else if (version > snapshotVersion) {
            send.accept(session, json);
        }
    }

    synchronized void snapshot(long version, String json, BiConsumer<WebSocketSession, String> send) {
        snapshotVersion = version;
        send.accept(session, json);
        pending.stream().filter(p -> p.version() > version).sorted(Comparator.comparingLong(Pending::version))
                .forEach(p -> send.accept(session, p.json()));
        pending.clear();
    }
}
