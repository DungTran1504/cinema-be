package com.cinema.core.staff;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code roles} là vai trò thật, kể cả khi người này chưa đổi mật khẩu tạm. */
public record StaffView(UUID id, String email, String name, List<String> roles, List<UUID> cinemaIds, boolean active,
                        boolean mustChangePassword, Instant tempPasswordExpiresAt, Instant lastSeenAt) {
}
