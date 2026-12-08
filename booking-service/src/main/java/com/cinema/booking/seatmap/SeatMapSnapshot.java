package com.cinema.booking.seatmap;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SeatMapSnapshot(UUID showtimeId, long version, String salesStatus, Instant salesCloseAt, Instant startsAt,
                              String movieTitle, String cinemaName, String roomName, int rows, int cols, List<String> rowLabels,
                              List<SeatState> seats) {
}
