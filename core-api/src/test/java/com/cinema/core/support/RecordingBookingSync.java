package com.cinema.core.support;

import com.cinema.common.web.ApiException;
import com.cinema.core.sync.BookingSync;
import com.cinema.core.sync.InventoryPayload;
import com.cinema.core.sync.PlatformStats;
import com.cinema.core.sync.TenantSyncPayload;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.HttpStatus;

public class RecordingBookingSync implements BookingSync {

    public record OnlineSales(UUID tenantId, List<UUID> showtimeIds, boolean enabled) {
    }

    private final List<TenantSyncPayload> tenants = new CopyOnWriteArrayList<>();
    private final Map<UUID, InventoryPayload> inventories = new ConcurrentHashMap<>();
    private final List<UUID> cancelled = new CopyOnWriteArrayList<>();
    private final List<OnlineSales> onlineSales = new CopyOnWriteArrayList<>();
    private volatile boolean failNext;
    private volatile boolean loseNextReply;
    private volatile String cancelCode;
    private final AtomicInteger lostOnlineSalesReplies = new AtomicInteger();
    private volatile String onlineSalesCode;
    private final AtomicReference<Runnable> beforeOpen = new AtomicReference<>();
    private final AtomicReference<Runnable> beforeUpsertTenant = new AtomicReference<>();
    private final AtomicReference<Runnable> beforeStats = new AtomicReference<>();
    private volatile PlatformStats stats;
    private volatile boolean statsDown;

    public void reset() {
        tenants.clear();
        inventories.clear();
        cancelled.clear();
        onlineSales.clear();
        failNext = false;
        loseNextReply = false;
        cancelCode = null;
        lostOnlineSalesReplies.set(0);
        onlineSalesCode = null;
        beforeOpen.set(null);
        beforeUpsertTenant.set(null);
        beforeStats.set(null);
        stats = new PlatformStats(List.of(), 0, new PlatformStats.Payments(0, 0), null);
        statsDown = false;
    }

    public void failNext() {
        failNext = true;
    }

    /** Lần mở bán hoặc đẩy rạp kế tiếp: booking làm xong nhưng phản hồi không về. */
    public void loseNextReply() {
        loseNextReply = true;
    }

    public void cancelReturns(String code) {
        cancelCode = code;
    }

    /** {@code times} lời gọi đổi cờ bán online kế tiếp tới booking nhưng phản hồi không về. */
    public void loseOnlineSalesReplies(int times) {
        lostOnlineSalesReplies.set(times);
    }

    public void onlineSalesReturns(String code) {
        onlineSalesCode = code;
    }

    /** Chạy một lần ở đầu openInventory, lúc giao dịch mở bán đang giữ khóa suất. */
    public void beforeOpen(Runnable action) {
        beforeOpen.set(action);
    }

    /** Chạy một lần ở đầu upsertTenant, lúc core đã đọc rạp mà booking chưa nhận. */
    public void beforeUpsertTenant(Runnable action) {
        beforeUpsertTenant.set(action);
    }

    public void stats(PlatformStats value) {
        stats = value;
    }

    /** Mọi lần hỏi số liệu từ đây tới reset() đều không có phản hồi. */
    public void statsDown() {
        statsDown = true;
    }

    /** Chạy một lần ở đầu platformStats. */
    public void beforeStats(Runnable action) {
        beforeStats.set(action);
    }

    private void maybeFail() {
        if (failNext) {
            failNext = false;
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "booking-service không phản hồi");
        }
    }

    @Override
    public void upsertTenant(TenantSyncPayload p) {
        Runnable action = beforeUpsertTenant.getAndSet(null);
        if (action != null) {
            action.run();
        }
        maybeFail();
        tenants.add(p);
        maybeLoseReply();
    }

    private void maybeLoseReply() {
        if (loseNextReply) {
            loseNextReply = false;
            failNext = true;
            maybeFail();
        }
    }

    @Override
    public void openInventory(UUID showtimeId, InventoryPayload p) {
        Runnable action = beforeOpen.getAndSet(null);
        if (action != null) {
            action.run();
        }
        maybeFail();
        inventories.put(showtimeId, p);
        maybeLoseReply();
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
    public void setOnlineSales(UUID tenantId, List<UUID> showtimeIds, boolean enabled) {
        maybeFail();
        onlineSales.add(new OnlineSales(tenantId, List.copyOf(showtimeIds), enabled));
        if (onlineSalesCode != null) {
            throw new ApiException(HttpStatus.NOT_FOUND, onlineSalesCode, "Không tìm thấy");
        }
        if (lostOnlineSalesReplies.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "booking-service không phản hồi");
        }
    }

    @Override
    public PlatformStats platformStats() {
        Runnable action = beforeStats.getAndSet(null);
        if (action != null) {
            action.run();
        }
        if (statsDown) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "booking-service không phản hồi");
        }
        return stats;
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

    /** Mọi lời gọi đổi cờ đã tới booking, theo thứ tự. */
    public List<OnlineSales> onlineSales() {
        return onlineSales;
    }

    public List<UUID> cancelled() {
        return cancelled;
    }
}
