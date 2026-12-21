package com.cinema.booking.hold;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record HoldResult(UUID holdId, String holdToken, Instant expiresAt, List<UUID> seatIds, String status, UUID orderId) {
}
