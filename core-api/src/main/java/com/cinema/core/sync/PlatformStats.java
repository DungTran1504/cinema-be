package com.cinema.core.sync;

import java.util.List;
import java.util.UUID;

/** Trả lời của booking-service; {@code tenants} chỉ có rạp đã bán vé tháng này, {@code stuck} là null khi booking chưa đo lần nào. */
public record PlatformStats(List<TenantStats> tenants, long previousTickets, Payments payments, Stuck stuck) {

    public record TenantStats(UUID tenantId, long tickets, long revenue) {
    }

    public record Payments(long failed, long total) {
    }

    public record Stuck(long refunds, long pendingOrders, long doubleSold, long missingTickets) {
    }

    public TenantStats tenant(UUID tenantId) {
        return tenants.stream().filter(t -> t.tenantId().equals(tenantId)).findFirst().orElseGet(() -> new TenantStats(tenantId, 0, 0));
    }
}
