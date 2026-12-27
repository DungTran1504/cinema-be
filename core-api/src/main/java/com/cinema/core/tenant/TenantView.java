package com.cinema.core.tenant;

import java.time.Instant;
import java.util.UUID;

public record TenantView(UUID id, String name, String slug, String status, String logoUrl, String brandColor,
                         int holdMinutes, int maxSeatsPerHold, long cinemaCount, Long ticketsThisMonth, Instant createdAt) {
}
