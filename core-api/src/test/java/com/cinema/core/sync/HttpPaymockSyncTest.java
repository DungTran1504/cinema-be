package com.cinema.core.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class HttpPaymockSyncTest {

    @Test
    void statsReadsPaymockReply() throws Exception {
        var request = new AtomicReference<String>();
        byte[] body = "{\"chaosUrl\":null,\"chaosOn\":false,\"webhooks\":{\"M12345678\":{\"sent\":5,\"total\":6}}}".getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            request.set(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + ex.getRequestHeaders().getFirst("X-Internal-Token"));
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        try {
            var stats = new HttpPaymockSync("http://127.0.0.1:" + server.getAddress().getPort(), "token", Clock.systemUTC()).stats();
            assertThat(request).hasValue("GET /internal/stats token");
            assertThat(stats).isEqualTo(new PaymockStats(null, false, Map.of("M12345678", new PaymockStats.Webhooks(5, 6))));
        } finally {
            server.stop(0);
        }
    }
}
