package com.cinema.core.cinema;

import com.cinema.common.domain.SeatType;
import java.util.UUID;

public record SeatRow(UUID id, String label, SeatType type, boolean broken, int row, int col, int span) {
}
