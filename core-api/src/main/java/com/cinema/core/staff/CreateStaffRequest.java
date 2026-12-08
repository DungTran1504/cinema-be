package com.cinema.core.staff;

import java.util.List;
import java.util.UUID;

public record CreateStaffRequest(String email, String name, String password, List<String> roles, List<UUID> cinemaIds) {
}
