package com.cinema.booking.payment;

import com.cinema.common.crypto.Hmac;
import com.cinema.common.web.ApiException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class PaymockGatewayClient implements PaymentGateway {

    static final String NOT_FOUND = "NOT_FOUND";
    static final String REJECTED = "PAYMENT_GATEWAY_REJECTED";

    private final RestClient client;
    private final JsonMapper json;

    PaymockGatewayClient(@Value("${cinema.paymock.base-url}") String baseUrl, JsonMapper json) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.json = json;
    }

    @Override
    public CreatedPayment create(PaymentRequest r) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("merchantCode", r.merchantCode());
        body.put("orderRef", r.orderRef());
        body.put("amount", r.amount());
        body.put("returnUrl", r.returnUrl());
        body.put("ipnUrl", r.ipnUrl());
        body.put("expiresInSeconds", r.expiresInSeconds());
        body.put("orderCode", r.orderCode());
        body.put("description", r.description());
        String raw = json.writeValueAsString(body);
        JsonNode res = call(() -> client.post().uri("/api/payments").contentType(MediaType.APPLICATION_JSON)
                .header("X-Signature", Hmac.sign(r.secret(), raw)).body(raw).retrieve().body(String.class));
        return new CreatedPayment(res.path("paymentId").asString(), res.path("payUrl").asString());
    }

    @Override
    public GatewayPayment get(String merchantCode, String secret, String paymentId) {
        JsonNode res = call(() -> client.get().uri("/api/payments/{id}", paymentId).header("X-Merchant-Code", merchantCode)
                .header("X-Signature", Hmac.sign(secret, paymentId)).retrieve().body(String.class), true);
        if (res == null) {
            return new GatewayPayment(paymentId, NOT_FOUND, 0);
        }
        return new GatewayPayment(paymentId, res.path("status").asString(), res.path("amount").asLong());
    }

    @Override
    public String cancel(String merchantCode, String secret, String paymentId) {
        JsonNode res = call(() -> client.post().uri("/api/payments/{id}/cancel", paymentId).header("X-Merchant-Code", merchantCode)
                .header("X-Signature", Hmac.sign(secret, paymentId)).retrieve().body(String.class));
        return res.path("status").asString();
    }

    @Override
    public void refund(String merchantCode, String secret, String paymentId) {
        call(() -> client.post().uri("/api/payments/{id}/refund", paymentId).header("X-Merchant-Code", merchantCode)
                .header("X-Signature", Hmac.sign(secret, paymentId)).retrieve().body(String.class));
    }

    private JsonNode call(java.util.function.Supplier<String> request) {
        return call(request, false);
    }

    /** 4xx là cổng từ chối (cấu hình sai), không phải lỗi tạm; 404 khi được phép thì trả null. */
    private JsonNode call(java.util.function.Supplier<String> request, boolean notFoundAsNull) {
        try {
            String body = request.get();
            return body == null ? json.createObjectNode() : json.readTree(body);
        } catch (HttpClientErrorException e) {
            if (notFoundAsNull && e.getStatusCode().value() == 404) {
                return null;
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, REJECTED, "Cổng thanh toán từ chối yêu cầu (" + e.getStatusCode().value() + ")");
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_UNAVAILABLE", "Cổng thanh toán không phản hồi");
        }
    }
}
