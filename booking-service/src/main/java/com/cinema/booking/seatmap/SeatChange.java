package com.cinema.booking.seatmap;

import com.cinema.booking.inventory.HeldBy;
import com.cinema.booking.inventory.SeatStatus;
import java.util.UUID;

public record SeatChange(UUID seatId, SeatStatus status, HeldBy heldBy) {
}
