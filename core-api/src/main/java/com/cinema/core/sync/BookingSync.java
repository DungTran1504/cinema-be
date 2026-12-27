package com.cinema.core.sync;

import java.util.List;
import java.util.UUID;

public interface BookingSync {

    void upsertTenant(TenantSyncPayload payload);

    void openInventory(UUID showtimeId, InventoryPayload payload);

    void cancelShowtime(UUID showtimeId);

    /** Bật/tắt bán online của các suất; gọi lại được, suất booking không biết thì bỏ qua. */
    void setOnlineSales(UUID tenantId, List<UUID> showtimeIds, boolean enabled);

    /** Số liệu mọi rạp cho chủ nền tảng: vé và doanh thu tháng này (giờ VN), vé tháng trước tới cùng thời điểm, 24 giờ thanh toán. */
    PlatformStats platformStats();
}
