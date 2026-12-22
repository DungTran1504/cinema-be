package com.cinema.booking.seatmap;

import java.util.UUID;

public record Availability(UUID showtimeId, long available, long total, long sold, long held) {
}
