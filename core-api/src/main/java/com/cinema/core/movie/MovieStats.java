package com.cinema.core.movie;

import java.util.UUID;

public record MovieStats(UUID movieId, long weekShows, long upcomingShows, long onSaleShows) {
}
