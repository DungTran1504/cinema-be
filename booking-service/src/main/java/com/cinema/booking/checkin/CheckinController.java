package com.cinema.booking.checkin;

import com.cinema.booking.security.StaffAccess;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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

    record CheckinRequest(String qr, String code, UUID showtimeId, List<UUID> showtimeIds) {

        /** Suất được phép quét; null = không giới hạn. */
        Set<UUID> allowed() {
            if (showtimeId == null && showtimeIds == null) {
                return null;
            }
            Set<UUID> ids = new HashSet<>();
            if (showtimeId != null) {
                ids.add(showtimeId);
            }
            if (showtimeIds != null) {
                ids.addAll(showtimeIds);
            }
            return ids;
        }
    }

    private final CheckinService checkins;

    CheckinController(CheckinService checkins) {
        this.checkins = checkins;
    }

    @PostMapping
    CheckinResult check(@RequestBody CheckinRequest r) {
        return checkins.check(r.qr(), r.code(), r.allowed(), StaffAccess.requireAny(StaffAccess.CHECKERS));
    }

    @GetMapping("/stats")
    CheckinStats stats(@RequestParam List<UUID> showtimeId) {
        return checkins.stats(showtimeId, StaffAccess.requireAny(StaffAccess.CHECKERS));
    }
}
