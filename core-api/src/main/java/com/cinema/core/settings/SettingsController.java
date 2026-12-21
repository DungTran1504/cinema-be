package com.cinema.core.settings;

import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.security.Access;
import com.cinema.core.tenant.TenantService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/admin/settings")
public class SettingsController {

    private final JdbcClient jdbc;
    private final TenantService tenants;

    SettingsController(JdbcClient jdbc, TenantService tenants) {
        this.jdbc = jdbc;
        this.tenants = tenants;
    }

    @GetMapping
    public SettingsView get() {
        Access.requireAny(Role.TENANT_OWNER);
        return load(TenantContext.require());
    }

    @PutMapping
    @Transactional
    public SettingsView put(@RequestBody SettingsView r) {
        Access.requireAny(Role.TENANT_OWNER);
        Map<String, Object> fields = new LinkedHashMap<>();
        if (r.holdMinutes() == null || r.holdMinutes() < 5 || r.holdMinutes() > 20) {
            fields.put("holdMinutes", "từ 5 đến 20 phút");
        }
        if (r.maxSeatsPerHold() == null || r.maxSeatsPerHold() < 1 || r.maxSeatsPerHold() > 10) {
            fields.put("maxSeatsPerHold", "từ 1 đến 10 ghế");
        }
        if (r.brandColor() != null && !r.brandColor().matches("^#[0-9A-Fa-f]{6}$")) {
            fields.put("brandColor", "dạng #RRGGBB");
        }
        if (!fields.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Cài đặt chưa hợp lệ", Map.of("fields", fields));
        }
        UUID id = TenantContext.require();
        // onlineSalesEnabled null ⇒ giữ giá trị cũ
        jdbc.sql("""
                        update tenant set logo_url = ?, brand_color = ?, hold_minutes = ?, max_seats_per_hold = ?,
                            online_sales_enabled = coalesce(?, online_sales_enabled) where id = ?""")
                .params(r.logoUrl(), r.brandColor(), r.holdMinutes(), r.maxSeatsPerHold(), r.onlineSalesEnabled(), id).update();
        tenants.syncTenant(id);
        return load(id);
    }

    private SettingsView load(UUID id) {
        return jdbc.sql("select logo_url, brand_color, hold_minutes, max_seats_per_hold, online_sales_enabled from tenant where id = ?").param(id)
                .query((rs, i) -> new SettingsView(rs.getString("logo_url"), rs.getString("brand_color"), rs.getInt("hold_minutes"),
                        rs.getInt("max_seats_per_hold"), rs.getBoolean("online_sales_enabled")))
                .single();
    }
}
