package com.cinema.common.security;

import com.cinema.common.web.ApiException;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record CinemaPrincipal(UUID userId, UUID tenantId, Set<Role> roles, Set<UUID> cinemaIds) {

    public static CinemaPrincipal from(Jwt jwt) {
        String tid = jwt.getClaimAsString(JwtClaimNames.TID);
        Set<Role> roles = EnumSet.noneOf(Role.class);
        List<String> rawRoles = jwt.getClaimAsStringList(JwtClaimNames.ROLES);
        if (rawRoles != null) {
            rawRoles.forEach(r -> roles.add(Role.valueOf(r)));
        }
        Set<UUID> cinemas = new LinkedHashSet<>();
        List<String> rawCinemas = jwt.getClaimAsStringList(JwtClaimNames.CINEMAS);
        if (rawCinemas != null) {
            rawCinemas.forEach(c -> cinemas.add(UUID.fromString(c)));
        }
        return new CinemaPrincipal(UUID.fromString(jwt.getSubject()),
                tid == null || tid.isBlank() ? null : UUID.fromString(tid), roles, cinemas);
    }

    /** Principal của request hiện tại; ném 401 nếu chưa đăng nhập. */
    public static CinemaPrincipal current() {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken t) {
            return from(t.getToken());
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Chưa đăng nhập");
    }

    public boolean has(Role role) {
        return roles.contains(role);
    }

    public boolean canAccessCinema(UUID cinemaId) {
        return cinemaIds.isEmpty() || cinemaIds.contains(cinemaId);
    }
}
