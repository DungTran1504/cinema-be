package com.cinema.core.auth;

import java.util.List;
import java.util.UUID;

public record UserView(UUID id, String email, String name, List<String> roles, UUID tenantId, List<UUID> cinemaIds) {
}
