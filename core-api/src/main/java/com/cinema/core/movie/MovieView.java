package com.cinema.core.movie;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record MovieView(UUID id, String title, int durationMinutes, String ageRating, List<String> genres, String language,
                        String description, String director, String castNames, String posterUrl, LocalDate releaseDate,
                        String status, int version) {
}
