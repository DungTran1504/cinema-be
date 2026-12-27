package com.cinema.booking.tenant;

import com.cinema.common.web.SentAt;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class InternalTenantController {

    private final TenantRefRepository tenants;

    InternalTenantController(TenantRefRepository tenants) {
        this.tenants = tenants;
    }

    @PutMapping("/internal/tenants/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void upsert(@PathVariable UUID id, @RequestHeader(name = SentAt.HEADER, required = false) Instant sentAt,
                @RequestBody TenantSyncPayload p) {
        tenants.upsert(new TenantSyncPayload(id, p.slug(), p.name(), p.status(), p.holdMinutes(), p.maxSeatsPerHold(),
                p.merchantCode(), p.merchantSecret(), p.onlineSalesEnabled()), sentAt);
    }
}
