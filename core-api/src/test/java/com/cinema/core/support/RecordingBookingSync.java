package com.cinema.core.support;

import com.cinema.common.web.ApiException;
import com.cinema.core.sync.BookingSync;
import com.cinema.core.sync.InventoryPayload;
import com.cinema.core.sync.TenantSyncPayload;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.HttpStatus;

public class RecordingBookingSync implements BookingSync {

    private final List<TenantSyncPayload> tenants = new CopyOnWriteArrayList<>();
    private final Map<UUID, InventoryPayload> inventories = new ConcurrentHashMap<>();
    private final List<UUID> cancelled = new CopyOnWriteArrayList<>();
    private volatile boolean failNext;
    private volatile String cancelCode;

    public void reset() {
        tenants.clear();
        inventories.clear();
        cancelled.clear();
        failNext = false;
        cancelCode = null;
    }

    public void failNext() {
        failNext = true;
    }

    public void cancelReturns(String code) {
        cancelCode = code;
    }

    private void maybeFail() {
        if (failNext) {
            failNext = false;
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "booking-service không phản hồi");
        }
    }

    @Override
    public void upsertTenant(TenantSyncPayload p) {
        maybeFail();
        tenants.add(p);
    }

    @Override
    public void openInventory(UUID showtimeId, InventoryPayload p) {
        maybeFail();
        inventories.put(showtimeId, p);
    }

    @Override
    public void cancelShowtime(UUID showtimeId) {
        maybeFail();
        if (cancelCode != null) {
            throw new ApiException(HttpStatus.CONFLICT, cancelCode, "Suất đã có vé");
        }
        cancelled.add(showtimeId);
    }

    @Override
    public Map<UUID, Long> ticketsThisMonth() {
        return Map.of();
    }

    public List<TenantSyncPayload> tenants() {
        return tenants;
    }

    public TenantSyncPayload last() {
        return tenants.get(tenants.size() - 1);
    }

    public InventoryPayload inventory(UUID showtimeId) {
        return inventories.get(showtimeId);
    }

    public List<UUID> cancelled() {
        return cancelled;
    }
}
