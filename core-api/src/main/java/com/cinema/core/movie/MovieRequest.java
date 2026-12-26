package com.cinema.core.movie;

import java.time.LocalDate;
import java.util.List;

public record MovieRequest(String title, Integer durationMinutes, String ageRating, List<String> genres, String language,
                           String description, String director, String castNames, String posterUrl, LocalDate releaseDate,
                           String status, Integer version) {
}
