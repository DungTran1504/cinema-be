package com.cinema.core.sync;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface BookingSync {

    void upsertTenant(TenantSyncPayload payload);

    void openInventory(UUID showtimeId, InventoryPayload payload);

    void cancelShowtime(UUID showtimeId);

    /** Bật/tắt bán online của các suất; gọi lại được, suất booking không biết thì bỏ qua. */
    void setOnlineSales(UUID tenantId, List<UUID> showtimeIds, boolean enabled);

    Map<UUID, Long> ticketsThisMonth();
}
