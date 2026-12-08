package com.cinema.common.tenant;

import java.util.UUID;

public record ResolvedTenant(UUID id, String slug, TenantStatus status) {
}
