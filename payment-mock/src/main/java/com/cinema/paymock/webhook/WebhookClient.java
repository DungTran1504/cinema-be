package com.cinema.paymock.webhook;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Gọi địa chỉ nhận webhook. Dùng thẳng HttpClient: RestClient đọc hết thân trả lời rồi mới đóng. */
@Component
class WebhookClient {

    record Reply(Integer status, String result) {
    }

    private static final int MAX_REPLY_BYTES = 2048;
    private static final long REPLY_BODY_SECONDS = 1;
    // Chỉ giữ thứ trông như một mã: thân trả lời là của người ngoài, không đưa vào DB.
    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9_.-]{1,40}");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final JsonMapper json;

    WebhookClient(JsonMapper json) {
        this.json = json;
    }

    Reply post(String url, String payload, String signature) {
        try {
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                    .header("X-Signature", signature).POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            return new Reply(response.statusCode(), result(response.body()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Reply(null, e.getClass().getSimpleName());
        } catch (IOException | RuntimeException e) {
            return new Reply(null, e.getClass().getSimpleName());
        }
    }

    private String result(InputStream body) {
        // Bên nhận im giữa chừng thì đóng luồng để thôi chờ; đã có mã trả lời nên lần gửi vẫn tính.
        CompletableFuture.delayedExecutor(REPLY_BODY_SECONDS, TimeUnit.SECONDS).execute(() -> close(body));
        try (body) {
            JsonNode reply = json.readTree(body.readNBytes(MAX_REPLY_BYTES));
            JsonNode code = reply.path("result").isString() ? reply.path("result") : reply.path("code");
            return code.isString() && CODE.matcher(code.stringValue()).matches() ? code.stringValue() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void close(InputStream body) {
        try {
            body.close();
        } catch (IOException ignored) {
            // Đằng nào cũng bỏ kết nối này.
        }
    }
}
