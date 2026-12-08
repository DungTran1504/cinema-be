package com.cinema.core.showtime;

import java.util.UUID;

public record OpenResult(UUID id, boolean ok, String code) {
}
