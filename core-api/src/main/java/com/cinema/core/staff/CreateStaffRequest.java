package com.cinema.core.staff;

import java.util.List;
import java.util.UUID;

/** Không gửi {@code password} thì hệ thống cấp mật khẩu tạm. */
public record CreateStaffRequest(String email, String name, String password, List<String> roles, List<UUID> cinemaIds) {
}
