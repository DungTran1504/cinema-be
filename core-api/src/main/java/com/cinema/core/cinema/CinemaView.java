package com.cinema.core.cinema;

import java.util.UUID;

public record CinemaView(UUID id, String name, String address, String openingHours) {
}
