package com.cinema.booking.checkin;

import com.cinema.booking.security.StaffAccess;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/booking/checkin")
class CheckinController {

    record CheckinRequest(String qr, UUID showtimeId) {
    }

    private final CheckinService checkins;

    CheckinController(CheckinService checkins) {
        this.checkins = checkins;
    }

    @PostMapping
    CheckinResult check(@RequestBody CheckinRequest r) {
        return checkins.check(r.qr(), r.showtimeId(), StaffAccess.requireAny(StaffAccess.CHECKERS));
    }

    @GetMapping("/stats")
    CheckinStats stats(@RequestParam UUID showtimeId) {
        return checkins.stats(showtimeId, StaffAccess.requireAny(StaffAccess.CHECKERS));
    }
}
