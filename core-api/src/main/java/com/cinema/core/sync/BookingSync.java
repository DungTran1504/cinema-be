package com.cinema.core.sync;

import java.util.Map;
import java.util.UUID;

public interface BookingSync {

    void upsertTenant(TenantSyncPayload payload);

    void openInventory(UUID showtimeId, InventoryPayload payload);

    void cancelShowtime(UUID showtimeId);

    Map<UUID, Long> ticketsThisMonth();
}
