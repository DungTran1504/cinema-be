package com.cinema.core.showtime;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/admin/showtimes")
class ShowtimeController {

    record OpenRequest(List<UUID> ids) {
    }

    record CopyRequest(UUID cinemaId, LocalDate fromDate, LocalDate toDate) {
    }

    private final ShowtimeService showtimes;

    ShowtimeController(ShowtimeService showtimes) {
        this.showtimes = showtimes;
    }

    @GetMapping
    List<ShowtimeView> list(@RequestParam UUID cinemaId, @RequestParam LocalDate date) {
        return showtimes.list(cinemaId, date);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ShowtimeView create(@RequestBody CreateShowtimeRequest r) {
        return showtimes.create(r);
    }

    @PutMapping("/{id}")
    ShowtimeView update(@PathVariable UUID id, @RequestBody CreateShowtimeRequest r) {
        return showtimes.update(id, r);
    }

    @PostMapping("/open")
    List<OpenResult> open(@RequestBody OpenRequest r) {
        return showtimes.open(r.ids() == null ? List.of() : r.ids());
    }

    @PostMapping("/{id}/cancel")
    ShowtimeView cancel(@PathVariable UUID id) {
        return showtimes.cancel(id);
    }

    @PostMapping("/copy")
    List<CopyResult> copy(@RequestBody CopyRequest r) {
        return showtimes.copy(r.cinemaId(), r.fromDate(), r.toDate());
    }
}
