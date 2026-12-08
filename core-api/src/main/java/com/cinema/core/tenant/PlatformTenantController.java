package com.cinema.core.tenant;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/platform/tenants")
class PlatformTenantController {

    record MerchantRequest(boolean regenerateSecret) {
    }

    private final TenantService tenants;

    PlatformTenantController(TenantService tenants) {
        this.tenants = tenants;
    }

    @GetMapping
    List<TenantView> list() {
        return tenants.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TenantView create(@Valid @RequestBody CreateTenantRequest r) {
        return tenants.create(r);
    }

    @PatchMapping("/{id}")
    TenantView update(@PathVariable UUID id, @Valid @RequestBody UpdateTenantRequest r) {
        return tenants.update(id, r);
    }

    @PutMapping("/{id}/merchant")
    MerchantView merchant(@PathVariable UUID id, @RequestBody MerchantRequest r) {
        return tenants.setMerchant(id, r.regenerateSecret());
    }
}
