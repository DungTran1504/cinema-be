package com.cinema.core.showtime;

import java.util.UUID;

public record CopyResult(UUID sourceId, UUID newId, String code) {
}
