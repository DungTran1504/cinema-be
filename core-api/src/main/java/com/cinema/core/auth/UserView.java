package com.cinema.core.auth;

import java.util.List;
import java.util.UUID;

/** Đang phải đổi mật khẩu thì {@code roles} rỗng: mọi API theo vai trò tự từ chối. */
public record UserView(UUID id, String email, String name, List<String> roles, UUID tenantId, List<UUID> cinemaIds,
                       boolean mustChangePassword) {
}
