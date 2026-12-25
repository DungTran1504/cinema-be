package com.cinema.core.cinema;

import java.util.Map;
import java.util.UUID;

public record RoomView(UUID id, UUID cinemaId, String name, RoomLayout layout, Map<String, Long> seatCounts, int version,
                       long onSaleShows) {
}
