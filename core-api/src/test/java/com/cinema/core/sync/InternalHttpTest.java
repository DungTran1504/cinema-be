package com.cinema.core.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.web.ApiException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class InternalHttpTest {

    HttpServer server;
    RestClient client;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/unauthorized", ex -> respond(ex, 401, ""));
        server.createContext("/html", ex -> respond(ex, 404, "<html>Not Found</html>"));
        server.createContext("/conflict", ex -> respond(ex, 409, "{\"code\":\"HAS_TICKETS\",\"message\":\"Suất đã có vé\"}"));
        server.start();
        client = InternalHttp.client("http://127.0.0.1:" + server.getAddress().getPort(), "token");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            ex.getResponseBody().write(bytes);
        }
        ex.close();
    }

    private ApiException failure(String path) {
        var thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> InternalHttp.call(() -> client.get().uri(path).retrieve().body(String.class)));
        assertThat(thrown).isInstanceOf(ApiException.class);
        return (ApiException) thrown;
    }

    @Test
    void internalAuthFailureIsNotPassedToAdmin() {
        // 401 nội bộ là lỗi cấu hình token, không được để admin tưởng phiên của mình hết hạn.
        var e = failure("/unauthorized");
        assertThat(e.getStatus().value()).isEqualTo(502);
        assertThat(e.getCode()).isEqualTo("SYNC_FAILED");
    }

    @Test
    void nonJsonClientErrorBecomesSyncFailed() {
        var e = failure("/html");
        assertThat(e.getStatus().value()).isEqualTo(502);
        assertThat(e.getCode()).isEqualTo("SYNC_FAILED");
    }

    @Test
    void domainErrorKeepsStatusAndCode() {
        var e = failure("/conflict");
        assertThat(e.getStatus().value()).isEqualTo(409);
        assertThat(e.getCode()).isEqualTo("HAS_TICKETS");
    }
}
