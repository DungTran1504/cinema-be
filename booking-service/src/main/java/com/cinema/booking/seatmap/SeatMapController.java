package com.cinema.booking.seatmap;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/booking/showtimes")
class SeatMapController {

    private final SeatMapQuery seatMaps;

    SeatMapController(SeatMapQuery seatMaps) {
        this.seatMaps = seatMaps;
    }

    @GetMapping("/{id}/seats")
    SeatMapSnapshot seats(@PathVariable UUID id) {
        return seatMaps.snapshot(id);
    }

    @GetMapping("/availability")
    List<Availability> availability(@RequestParam String ids) {
        return seatMaps.availability(Arrays.stream(ids.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(UUID::fromString).toList());
    }
}
