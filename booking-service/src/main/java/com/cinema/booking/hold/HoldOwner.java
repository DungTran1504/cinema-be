package com.cinema.booking.hold;

import java.util.UUID;

public sealed interface HoldOwner {

    /** Khách online; token null khi tạo lượt giữ mới. */
    record Online(String token) implements HoldOwner {
    }

    record Counter(UUID userId) implements HoldOwner {
    }
}
