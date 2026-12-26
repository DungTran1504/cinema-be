package com.cinema.booking.inventory;

import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import com.cinema.booking.seatmap.SeatMapQuery;
import com.cinema.booking.seatmap.SeatMapSnapshot;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InternalShowtimeController {

    record OnlineSalesRequest(UUID tenantId, List<UUID> showtimeIds, Boolean enabled) {
    }

    private final InventoryService inventory;
    private final ShowtimeTenants showtimeTenants;
    private final SeatMapQuery seatMaps;

    InternalShowtimeController(InventoryService inventory, ShowtimeTenants showtimeTenants, SeatMapQuery seatMaps) {
        this.inventory = inventory;
        this.showtimeTenants = showtimeTenants;
        this.seatMaps = seatMaps;
    }

    /** Ảnh chụp sơ đồ ghế cho realtime-gateway (không có X-Tenant). */
    @GetMapping("/internal/showtimes/{id}/snapshot")
    SeatMapSnapshot snapshot(@PathVariable UUID id) {
        return asTenant(requireTenant(id), () -> seatMaps.snapshot(id));
    }

    @PutMapping("/internal/showtimes/{id}/inventory")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void open(@PathVariable UUID id, @RequestBody InventoryPayload p) {
        UUID tenant = showtimeTenants.of(id).orElse(p.tenantId());
        if (tenant == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thiếu tenantId");
        }
        asTenant(tenant, () -> {
            inventory.open(id, p);
            return null;
        });
    }

    @PostMapping("/internal/showtimes/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@PathVariable UUID id) {
        asTenant(requireTenant(id), () -> {
            inventory.cancel(id);
            return null;
        });
    }

    @PostMapping("/internal/showtimes/online-sales")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void onlineSales(@RequestBody OnlineSalesRequest r) {
        if (r.tenantId() == null || r.showtimeIds() == null || r.enabled() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thiếu tenantId, showtimeIds hoặc enabled");
        }
        asTenant(r.tenantId(), () -> {
            inventory.setOnlineSales(r.showtimeIds(), r.enabled());
            return null;
        });
    }

    protected UUID requireTenant(UUID showtimeId) {
        return showtimeTenants.of(showtimeId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất"));
    }

    protected static <T> T asTenant(UUID tenant, Supplier<T> work) {
        TenantContext.set(tenant);
        try {
            return work.get();
        } finally {
            TenantContext.clear();
        }
    }
}
