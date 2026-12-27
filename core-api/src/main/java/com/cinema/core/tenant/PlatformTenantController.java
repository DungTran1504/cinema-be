package com.cinema.core.tenant;

import com.cinema.core.staff.IssuedStaff;
import com.cinema.core.staff.OwnerService;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/core/platform")
class PlatformTenantController {

    record MerchantRequest(boolean regenerateSecret) {
    }

    private final TenantService tenants;
    private final OwnerService owners;
    private final PlatformOverviewService overview;

    PlatformTenantController(TenantService tenants, OwnerService owners, PlatformOverviewService overview) {
        this.tenants = tenants;
        this.owners = owners;
        this.overview = overview;
    }

    @GetMapping("/overview")
    PlatformOverview overview() {
        return overview.overview();
    }

    @GetMapping("/tenants")
    List<TenantView> list() {
        return tenants.list();
    }

    @GetMapping("/tenants/{id}")
    TenantDetail detail(@PathVariable UUID id) {
        return overview.detail(id);
    }

    @PostMapping("/tenants")
    ResponseEntity<CreatedTenant> create(@Valid @RequestBody CreateTenantRequest r) {
        return secret(HttpStatus.CREATED, tenants.create(r));
    }

    @PatchMapping("/tenants/{id}")
    TenantView update(@PathVariable UUID id, @Valid @RequestBody UpdateTenantRequest r) {
        return tenants.update(id, r);
    }

    @PostMapping("/tenants/{id}/logo")
    TenantView logo(@PathVariable UUID id, @RequestParam("file") MultipartFile file) throws IOException {
        return tenants.setLogo(id, file.getContentType(), file.getBytes());
    }

    @PutMapping("/tenants/{id}/merchant")
    ResponseEntity<MerchantView> merchant(@PathVariable UUID id, @RequestBody MerchantRequest r) {
        return secret(HttpStatus.OK, tenants.setMerchant(id, r.regenerateSecret()));
    }

    @PostMapping("/tenants/{id}/owners/{userId}/temp-password")
    ResponseEntity<IssuedStaff> reissueOwnerPassword(@PathVariable UUID id, @PathVariable UUID userId) {
        return secret(HttpStatus.OK, owners.reissue(id, userId));
    }

    /** Có mật khẩu hoặc khóa trong thân: không để nơi nào lưu lại. */
    private static <T> ResponseEntity<T> secret(HttpStatus status, T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
