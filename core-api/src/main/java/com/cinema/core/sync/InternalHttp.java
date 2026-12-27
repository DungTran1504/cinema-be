package com.cinema.core.sync;

import com.cinema.common.web.ApiException;
import com.cinema.common.web.SentAt;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** RestClient gọi endpoint /internal của service khác: 4xx có mã lỗi JSON giữ nguyên, còn lại → SYNC_FAILED (502). */
final class InternalHttp {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Logger log = LoggerFactory.getLogger(InternalHttp.class);

    private InternalHttp() {
    }

    static RestClient client(String baseUrl, String token, Clock clock) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("X-Internal-Token", token)
                .requestInitializer(req -> req.getHeaders().set(SentAt.HEADER, clock.instant().toString()))
                .defaultStatusHandler(HttpStatusCode::is4xxClientError, (req, res) -> {
                    int status = res.getStatusCode().value();
                    if (status == 401 || status == 403) {
                        // Lỗi cấu hình token nội bộ: không để admin tưởng phiên của mình hết hạn.
                        log.error("Gọi nội bộ {} bị từ chối ({}), kiểm X-Internal-Token", req.getURI(), status);
                        throw syncFailed();
                    }
                    JsonNode body;
                    try {
                        body = JSON.readTree(res.getBody().readAllBytes());
                    } catch (RuntimeException e) {
                        throw syncFailed();
                    }
                    String code = body == null ? "" : body.path("code").asString("");
                    if (code.isEmpty()) {
                        throw syncFailed();
                    }
                    throw new ApiException(HttpStatus.valueOf(status), code, body.path("message").asString("Lỗi đồng bộ"));
                })
                .defaultStatusHandler(HttpStatusCode::is5xxServerError, (req, res) -> {
                    throw syncFailed();
                })
                .build();
    }

    static <T> T call(Supplier<T> call) {
        try {
            return call.get();
        } catch (ResourceAccessException e) {
            throw syncFailed();
        }
    }

    static ApiException syncFailed() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "Không đồng bộ được với dịch vụ khác");
    }
}
