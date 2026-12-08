package com.cinema.core.showtime;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record CreateShowtimeRequest(UUID roomId, UUID movieId, OffsetDateTime startsAt, String format, String language,
                                    Map<String, Long> prices) {
}
