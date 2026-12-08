package com.cinema.core.showtime;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ShowtimeView(UUID id, UUID cinemaId, UUID roomId, String roomName, UUID movieId, String movieTitle,
                           Instant startsAt, Instant endsAt, Instant salesCloseAt, String format, String language,
                           String status, Map<String, Long> prices) {
}
