package com.cinema.core.staff;

import com.cinema.core.auth.UserAccounts;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code roles} là vai trò thật, kể cả khi người này chưa đổi mật khẩu tạm. */
public record StaffView(UUID id, String email, String name, List<String> roles, List<UUID> cinemaIds, boolean active,
                        boolean mustChangePassword, Instant tempPasswordExpiresAt, Instant lastSeenAt) {

    public static StaffView of(UserAccounts.UserRow u) {
        return new StaffView(u.id(), u.email(), u.name(), u.roles(), u.cinemaIds(), u.active(), u.mustChangePassword(),
                u.tempPasswordExpiresAt(), u.lastSeenAt());
    }
}
