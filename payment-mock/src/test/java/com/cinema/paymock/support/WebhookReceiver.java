package com.cinema.paymock.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Máy chủ HTTP nhỏ đóng vai booking-service nhận webhook. */
public final class WebhookReceiver implements AutoCloseable {

    public record Received(String rawBody, String signature, JsonNode json) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final AtomicInteger failTimes = new AtomicInteger();

    public WebhookReceiver() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/hook", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            int status;
            if (failTimes.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                status = 500;
            } else {
                String raw = new String(body, StandardCharsets.UTF_8);
                received.add(new Received(raw, exchange.getRequestHeaders().getFirst("X-Signature"), JSON.readTree(raw)));
                status = 200;
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort() + "/hook";
    }

    public void failTimes(int n) {
        failTimes.set(n);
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
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
