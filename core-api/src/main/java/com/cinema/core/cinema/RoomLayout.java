package com.cinema.core.cinema;

import java.util.List;

public record RoomLayout(int rows, int cols, List<String> rowLabels, List<LayoutSeat> seats) {
}
