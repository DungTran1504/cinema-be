package com.cinema.core.cinema;

import com.cinema.common.domain.SeatType;

public record LayoutSeat(int row, int col, int span, SeatType type, String label, boolean broken) {
}
