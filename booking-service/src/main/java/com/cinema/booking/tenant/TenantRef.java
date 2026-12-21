package com.cinema.booking.tenant;

import com.cinema.common.tenant.TenantStatus;
import java.util.UUID;

public record TenantRef(UUID id, String slug, String name, TenantStatus status, int holdMinutes, int maxSeatsPerHold,
                        String merchantCode, String merchantSecret, boolean onlineSalesEnabled) {
}
