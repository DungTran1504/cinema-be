package com.cinema.booking.seatmap;

import com.cinema.booking.inventory.HeldBy;
import com.cinema.booking.inventory.SeatStatus;
import com.cinema.common.domain.SeatType;
import java.util.UUID;

public record SeatState(UUID seatId, String label, SeatType type, long price, SeatStatus status, HeldBy heldBy, int row, int col,
                        int span) {
}
