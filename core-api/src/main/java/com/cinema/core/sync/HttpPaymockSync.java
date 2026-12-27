package com.cinema.core.sync;

import java.time.Clock;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class HttpPaymockSync implements PaymockSync {

    private final RestClient client;

    HttpPaymockSync(@Value("${cinema.paymock.base-url}") String baseUrl, @Value("${cinema.internal-token}") String token, Clock clock) {
        this.client = InternalHttp.client(baseUrl, token, clock);
    }

    @Override
    public void upsertMerchant(String code, String name, String secret) {
        InternalHttp.call(() -> client.put().uri("/internal/merchants/{code}", code)
                .body(Map.of("name", name, "secret", secret)).retrieve().toBodilessEntity());
    }

    @Override
    public PaymockStats stats() {
        return InternalHttp.call(() -> client.get().uri("/internal/stats").retrieve().body(PaymockStats.class));
    }
}
