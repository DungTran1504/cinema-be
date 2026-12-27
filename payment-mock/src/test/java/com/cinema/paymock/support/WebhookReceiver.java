package com.cinema.paymock.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Máy chủ HTTP nhỏ đóng vai booking-service nhận webhook. */
public final class WebhookReceiver implements AutoCloseable {

    public record Received(String rawBody, String signature, JsonNode json) {
    }

    private enum Ending { NORMAL, FOREVER, STALLED }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final AtomicInteger failTimes = new AtomicInteger();
    private final AtomicInteger hits = new AtomicInteger();
    private final AtomicLong bytesSent = new AtomicLong();
    private volatile int status = 200;
    private volatile String reply = "";
    private volatile Ending ending = Ending.NORMAL;

    public WebhookReceiver() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setExecutor(threads);
        server.createContext("/hook", exchange -> {
            try (exchange) {
                hits.incrementAndGet();
                String raw = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (failTimes.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                    exchange.sendResponseHeaders(500, -1);
                    return;
                }
                received.add(new Received(raw, exchange.getRequestHeaders().getFirst("X-Signature"), JSON.readTree(raw)));
                respond(exchange);
            }
        });
        server.start();
    }

    private void respond(HttpExchange exchange) throws IOException {
        byte[] body = reply.getBytes(StandardCharsets.UTF_8);
        if (ending == Ending.NORMAL) {
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
            return;
        }
        exchange.sendResponseHeaders(status, 0);
        // Bên gửi ngắt kết nối thì write ném IOException và vòng lặp dừng.
        do {
            exchange.getResponseBody().write(body);
            exchange.getResponseBody().flush();
            bytesSent.addAndGet(body.length);
        } while (ending == Ending.FOREVER);
        while (ending == Ending.STALLED) {
            LockSupport.parkNanos(20_000_000);
        }
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort() + "/hook";
    }

    public void failTimes(int n) {
        failTimes.set(n);
    }

    public void reply(int newStatus, String body) {
        status = newStatus;
        reply = body;
    }

    /** Gửi lặp lại {@code body} mãi không dứt. */
    public void replyForever(String body) {
        reply(200, body);
        ending = Ending.FOREVER;
    }

    /** Gửi {@code body} rồi im, không đóng kết nối. */
    public void replyThenStall(String body) {
        reply(200, body);
        ending = Ending.STALLED;
    }

    /** Số lần được gọi, kể cả lần trả lỗi. */
    public int hits() {
        return hits.get();
    }

    /** Số byte đã đẩy đi được khi trả lời không dứt. */
    public long bytesSent() {
        return bytesSent.get();
    }

    public List<Received> received() {
        return received;
    }

    public List<String> statuses() {
        return received.stream().map(r -> r.json().path("status").asString()).toList();
    }

    public List<String> eventIds() {
        return received.stream().map(r -> r.json().path("eventId").asString()).toList();
    }

    public void clear() {
        received.clear();
        failTimes.set(0);
        hits.set(0);
        bytesSent.set(0);
        reply(200, "");
        ending = Ending.NORMAL;
    }

    @Override
    public void close() {
        clear();
        server.stop(0);
        threads.close();
    }
}
