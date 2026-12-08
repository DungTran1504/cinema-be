package com.cinema.booking.security;

import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.Role;
import com.cinema.common.web.ApiException;
import java.util.Arrays;
import org.springframework.http.HttpStatus;

public final class StaffAccess {

    public static final Role[] SELLERS = {Role.CASHIER, Role.CINEMA_MANAGER, Role.TENANT_OWNER};
    public static final Role[] CHECKERS = {Role.TICKET_CHECKER, Role.CINEMA_MANAGER, Role.TENANT_OWNER};
    public static final Role[] MANAGERS = {Role.CINEMA_MANAGER, Role.TENANT_OWNER};
    public static final Role[] ORDER_VIEWERS = {Role.CASHIER, Role.CINEMA_MANAGER, Role.TENANT_OWNER};

    private StaffAccess() {
    }

    public static CinemaPrincipal requireAny(Role... roles) {
        CinemaPrincipal p = CinemaPrincipal.current();
        if (p.tenantId() == null || Arrays.stream(roles).noneMatch(p::has)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền");
        }
        return p;
    }
}
