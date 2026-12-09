package com.cinema.realtime;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.context.SmartLifecycle;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/** Khi pod tắt: báo client nối lại (sang pod khác) rồi đóng với mã 1012. Chạy trước khi web server dừng. */
public class GracefulReconnect implements SmartLifecycle {

    private static final Duration FLUSH_WAIT = Duration.ofSeconds(2);

    private final Supplier<Collection<WebSocketSession>> sessions;
    private volatile boolean running;

    public GracefulReconnect(Supplier<Collection<WebSocketSession>> sessions) {
        this.sessions = sessions;
    }

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        List<WebSocketSession> all = List.copyOf(sessions.get());
        for (WebSocketSession s : all) {
            try {
                s.sendMessage(new TextMessage(Messages.simple("reconnect")));
            } catch (Exception ignored) {
                // phiên có thể đã đóng
            }
        }
        // Luồng khác đang gửi thì tin nằm trong bộ đệm của decorator; đóng ngay sẽ bỏ mất tin.
        long deadline = System.nanoTime() + FLUSH_WAIT.toNanos();
        for (WebSocketSession s : all) {
            while (sending(s) && System.nanoTime() < deadline) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        for (WebSocketSession s : all) {
            try {
                s.close(CloseStatus.SERVICE_RESTARTED);
            } catch (Exception ignored) {
                // phiên có thể đã đóng
            }
        }
    }

    private static boolean sending(WebSocketSession s) {
        return s instanceof ConcurrentWebSocketSessionDecorator d && (d.getBufferSize() > 0 || d.getTimeSinceSendStarted() > 0);
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
