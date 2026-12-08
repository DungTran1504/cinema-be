package com.cinema.booking.seatmap;

import java.util.List;
import java.util.UUID;

/** publishedAt: epoch ms lúc phát sau commit (0 khi chưa phát) — gateway dùng đo độ trễ tới client. */
public record SeatsChanged(UUID showtimeId, long version, List<SeatChange> changes, long publishedAt) {

    public SeatsChanged(UUID showtimeId, long version, List<SeatChange> changes) {
        this(showtimeId, version, changes, 0);
    }
}
