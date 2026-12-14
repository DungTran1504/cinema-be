package com.cinema.realtime;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/** Đếm số lời gọi gửi đang chạy: tin trong bộ đệm luôn được gửi bên trong một lời gọi như vậy. */
class TrackedSession extends ConcurrentWebSocketSessionDecorator {

    private final AtomicInteger sending = new AtomicInteger();

    TrackedSession(WebSocketSession delegate, int sendTimeLimit, int bufferSizeLimit) {
        super(delegate, sendTimeLimit, bufferSizeLimit);
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) throws IOException {
        sending.incrementAndGet();
        try {
            super.sendMessage(message);
        } finally {
            sending.decrementAndGet();
        }
    }

    /** Đã gửi hết: không lời gọi nào đang chạy và bộ đệm rỗng. */
    boolean idle() {
        return sending.get() == 0 && getBufferSize() == 0;
    }
}
