package com.cinema.core.staff;

import java.util.List;
import java.util.UUID;

public record StaffView(UUID id, String email, String name, List<String> roles, List<UUID> cinemaIds, boolean active) {
}
