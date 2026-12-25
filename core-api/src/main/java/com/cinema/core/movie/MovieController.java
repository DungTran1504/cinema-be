package com.cinema.core.movie;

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
@RequestMapping("/api/v1/core/admin/movies")
class MovieController {

    private final MovieService movies;

    MovieController(MovieService movies) {
        this.movies = movies;
    }

    @GetMapping
    List<MovieView> list(@RequestParam(required = false) String status) {
        return movies.list(status);
    }

    @GetMapping("/stats")
    List<MovieStats> stats() {
        return movies.stats();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    MovieView create(@RequestBody MovieRequest r) {
        return movies.create(r);
    }

    @PutMapping("/{id}")
    MovieView update(@PathVariable UUID id, @RequestBody MovieRequest r) {
        return movies.update(id, r);
    }
}
