package com.cinema.booking.checkin;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** result: VALID | ALREADY_USED | WRONG_SHOWTIME | WRONG_TENANT | VOID | INVALID. guests: số khách của seatLabels (ghế đôi tính 2). */
public record CheckinResult(String result, List<String> seatLabels, String roomName, Instant startsAt, Instant usedAt,
                            UUID cinemaId, String cinemaName, String movieTitle, String orderCode, int guests) {

    static CheckinResult of(String result) {
        return new CheckinResult(result, List.of(), null, null, null, null, null, null, null, 0);
    }
}
