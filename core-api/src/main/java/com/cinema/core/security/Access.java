package com.cinema.core.security;

import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.Role;
import com.cinema.common.web.ApiException;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public final class Access {

    private Access() {
    }

    public static CinemaPrincipal requireAny(Role... roles) {
        CinemaPrincipal p = CinemaPrincipal.current();
        if (p.tenantId() == null || Arrays.stream(roles).noneMatch(p::has)) {
            throw forbidden();
        }
        return p;
    }

    public static void requireCinema(CinemaPrincipal p, UUID cinemaId) {
        if (!p.canAccessCinema(cinemaId)) {
            throw forbidden();
        }
    }

    public static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền");
    }

    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy");
    }

    public static final Role[] STAFF = Role.values();
    public static final Role[] MANAGERS = {Role.TENANT_OWNER, Role.CINEMA_MANAGER};
}
