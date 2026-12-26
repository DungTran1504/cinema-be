package com.cinema.core.cinema;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/admin")
class CinemaController {

    private final CinemaService cinemas;

    CinemaController(CinemaService cinemas) {
        this.cinemas = cinemas;
    }

    @GetMapping("/cinemas")
    List<AdminCinemaView> list() {
        return cinemas.cinemas();
    }

    @PostMapping("/cinemas")
    @ResponseStatus(HttpStatus.CREATED)
    AdminCinemaView create(@RequestBody CinemaService.CinemaRequest r) {
        return cinemas.createCinema(r);
    }

    @PutMapping("/cinemas/{id}")
    AdminCinemaView update(@PathVariable UUID id, @RequestBody CinemaService.CinemaRequest r) {
        return cinemas.updateCinema(id, r);
    }

    @GetMapping("/cinemas/{cinemaId}/rooms")
    List<RoomView> rooms(@PathVariable UUID cinemaId) {
        return cinemas.rooms(cinemaId);
    }

    @PostMapping("/cinemas/{cinemaId}/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    RoomView createRoom(@PathVariable UUID cinemaId, @RequestBody CinemaService.RoomRequest r) {
        return cinemas.createRoom(cinemaId, r);
    }

    @GetMapping("/rooms/{id}")
    RoomView room(@PathVariable UUID id) {
        return cinemas.room(id);
    }

    @PutMapping("/rooms/{id}")
    RoomView updateRoom(@PathVariable UUID id, @RequestBody CinemaService.RoomRequest r) {
        return cinemas.updateRoom(id, r);
    }
}
