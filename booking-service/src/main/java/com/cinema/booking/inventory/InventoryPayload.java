package com.cinema.booking.inventory;

import com.cinema.common.domain.SeatType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record InventoryPayload(UUID tenantId, UUID cinemaId, String cinemaName, String roomName, String movieTitle,
                               Instant startsAt, Instant salesCloseAt, int rows, int cols, List<String> rowLabels,
                               List<InventorySeat> seats, String format, String language, String ageRating, String posterUrl,
                               Boolean onlineSales) {

    public record InventorySeat(UUID seatId, String label, SeatType type, long price, boolean blocked, int row, int col, int span) {
    }
}
