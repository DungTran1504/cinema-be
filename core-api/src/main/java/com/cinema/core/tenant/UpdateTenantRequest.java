package com.cinema.core.tenant;

import com.cinema.common.tenant.TenantStatus;
import jakarta.validation.constraints.Pattern;

public record UpdateTenantRequest(String name, TenantStatus status,
                                  @Pattern(regexp = "^#[0-9A-Fa-f]{6}$") String brandColor, String logoUrl) {
}
