package com.cinema.realtime;

import org.springframework.context.SmartLifecycle;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/** Khi pod tắt: báo client nối lại (sang pod khác) rồi đóng với mã 1012. Chạy trước khi web server dừng. */
public class GracefulReconnect implements SmartLifecycle {

    private final SeatSocketHandler handler;
    private volatile boolean running;

    public GracefulReconnect(SeatSocketHandler handler) {
        this.handler = handler;
    }

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        for (WebSocketSession s : handler.openSessions()) {
            try {
                s.sendMessage(new TextMessage(Messages.simple("reconnect")));
                s.close(CloseStatus.SERVICE_RESTARTED);
            } catch (Exception ignored) {
                // phiên có thể đã đóng
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
