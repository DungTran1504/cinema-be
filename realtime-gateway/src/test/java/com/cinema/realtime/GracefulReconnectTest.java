package com.cinema.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

class GracefulReconnectTest {

    @Test
    void reconnectIsDeliveredBeforeCloseEvenWhileAnotherThreadIsSending() throws Exception {
        var events = new CopyOnWriteArrayList<String>();
        var pingStarted = new CountDownLatch(1);
        var releasePing = new CountDownLatch(1);
        WebSocketSession raw = mock(WebSocketSession.class);
        when(raw.getId()).thenReturn("s1");
        when(raw.isOpen()).thenReturn(true);
        doAnswer(inv -> {
            WebSocketMessage<?> m = inv.getArgument(0);
            if (m instanceof PingMessage) {
                pingStarted.countDown();
                releasePing.await(5, TimeUnit.SECONDS);
                events.add("ping");
            } else if (m instanceof TextMessage t) {
                events.add("text:" + t.getPayload());
            }
            return null;
        }).when(raw).sendMessage(any());
        doAnswer(inv -> events.add("close:" + ((CloseStatus) inv.getArgument(0)).getCode())).when(raw).close(any(CloseStatus.class));
        var session = new ConcurrentWebSocketSessionDecorator(raw, 5_000, 512 * 1024);

        // Luồng ping đang giữ quyền gửi của phiên đúng lúc pod tắt.
        var pinger = new Thread(() -> {
            try {
                session.sendMessage(new PingMessage());
            } catch (Exception ignored) {
                // không xảy ra với phiên giả
            }
        });
        pinger.start();
        assertThat(pingStarted.await(5, TimeUnit.SECONDS)).isTrue();
        new Thread(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            releasePing.countDown();
        }).start();

        new GracefulReconnect(() -> List.of(session)).stop();
        pinger.join(5_000);

        assertThat(events).containsSubsequence("text:" + Messages.simple("reconnect"), "close:1012");
    }
}
