package com.cinema.common.tenant;

import com.cinema.common.logging.LogFields;
import com.cinema.common.web.ApiException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;

public final class TenantContext {

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(UUID tenantId) {
        CURRENT.set(tenantId);
        LogFields.put(LogFields.TENANT, tenantId);
    }

    public static Optional<UUID> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static UUID require() {
        UUID id = CURRENT.get();
        if (id == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "TENANT_NOT_FOUND", "Không xác định được rạp");
        }
        return id;
    }

    public static void clear() {
        CURRENT.remove();
        MDC.remove(LogFields.TENANT);
    }
}
