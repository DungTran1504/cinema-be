package com.cinema.core.sync;

import com.cinema.common.time.CinemaTime;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class HttpBookingSync implements BookingSync {

    private final RestClient client;
    private final Clock clock;

    HttpBookingSync(@Value("${cinema.booking.base-url}") String baseUrl, @Value("${cinema.internal-token}") String token, Clock clock) {
        this.client = InternalHttp.client(baseUrl, token);
        this.clock = clock;
    }

    @Override
    public void upsertTenant(TenantSyncPayload payload) {
        InternalHttp.call(() -> client.put().uri("/internal/tenants/{id}", payload.id()).body(payload).retrieve().toBodilessEntity());
    }

    @Override
    public void openInventory(UUID showtimeId, InventoryPayload payload) {
        InternalHttp.call(() -> client.put().uri("/internal/showtimes/{id}/inventory", showtimeId).body(payload).retrieve().toBodilessEntity());
    }

    @Override
    public void cancelShowtime(UUID showtimeId) {
        InternalHttp.call(() -> client.post().uri("/internal/showtimes/{id}/cancel", showtimeId).retrieve().toBodilessEntity());
    }

    @Override
    public void setOnlineSales(UUID tenantId, List<UUID> showtimeIds, boolean enabled) {
        InternalHttp.call(() -> client.post().uri("/internal/showtimes/online-sales")
                .body(Map.of("tenantId", tenantId, "showtimeIds", showtimeIds, "enabled", enabled)).retrieve().toBodilessEntity());
    }

    @Override
    public Map<UUID, Long> ticketsThisMonth() {
        LocalDate first = CinemaTime.businessDate(clock.instant()).withDayOfMonth(1);
        Map<String, Long> raw = InternalHttp.call(() -> client.get()
                .uri(b -> b.path("/internal/stats/tickets").queryParam("from", CinemaTime.startOfDay(first)).build())
                .retrieve().body(new ParameterizedTypeReference<Map<String, Long>>() { }));
        Map<UUID, Long> result = new HashMap<>();
        if (raw != null) {
            raw.forEach((k, v) -> result.put(UUID.fromString(k), v));
        }
        return result;
    }
}
