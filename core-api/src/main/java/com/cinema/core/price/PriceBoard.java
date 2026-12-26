package com.cinema.core.price;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** {@code different} chỉ gồm những suất gần nhất, {@code differentTotal} đếm hết. */
public record PriceBoard(Map<String, Long> prices, Instant updatedAt, String updatedBy, List<DifferentShow> different,
                         long differentTotal) {

    /** {@code prices} chỉ có loại ghế còn bán được trong phòng. */
    public record DifferentShow(UUID id, String movieTitle, String roomName, Instant startsAt, String format, String status,
                                Map<String, Long> prices) {
    }
}
