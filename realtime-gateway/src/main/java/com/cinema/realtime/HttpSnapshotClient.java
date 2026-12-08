package com.cinema.realtime;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class HttpSnapshotClient implements SnapshotClient {

    private final RestClient client;

    HttpSnapshotClient(@Value("${cinema.booking.base-url}") String baseUrl, @Value("${cinema.internal-token}") String token) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).defaultHeader("X-Internal-Token", token).build();
    }

    @Override
    public Optional<String> snapshotJson(UUID showtimeId) {
        return client.get().uri("/internal/showtimes/{id}/snapshot", showtimeId).exchange((req, res) -> {
            if (res.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                return Optional.<String>empty();
            }
            if (!res.getStatusCode().is2xxSuccessful()) {
                throw new IllegalStateException("booking trả " + res.getStatusCode());
            }
            return Optional.of(new String(res.getBody().readAllBytes()));
        });
    }
}
