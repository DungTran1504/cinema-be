package com.cinema.core.cinema;

import java.util.UUID;

public record AdminCinemaView(UUID id, String name, String address, String openingHours, long roomCount) {
}
