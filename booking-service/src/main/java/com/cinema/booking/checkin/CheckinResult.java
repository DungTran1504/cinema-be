package com.cinema.booking.checkin;

import java.time.Instant;
import java.util.List;

/** result: VALID | ALREADY_USED | WRONG_SHOWTIME | WRONG_TENANT | VOID | INVALID */
public record CheckinResult(String result, List<String> seatLabels, String roomName, Instant startsAt, Instant usedAt) {

    static CheckinResult of(String result) {
        return new CheckinResult(result, List.of(), null, null, null);
    }
}
