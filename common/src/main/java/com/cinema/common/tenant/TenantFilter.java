package com.cinema.common.tenant;

import com.cinema.common.security.JwtClaimNames;
import com.cinema.common.web.ErrorResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import com.cinema.common.logging.LogFields;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/** Xác định rạp của request: claim tid trong JWT, hoặc header X-Tenant (slug). */
public class TenantFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Tenant";

    private final TenantResolver resolver;

    public TenantFilter(TenantResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            Optional<UUID> fromJwt = jwtTenant();
            String slug = request.getHeader(HEADER);
            UUID tenant = fromJwt.orElse(null);
            if (slug != null && !slug.isBlank()) {
                Optional<ResolvedTenant> resolved = resolver.bySlug(slug.trim());
                if (resolved.isEmpty()) {
                    ErrorResponses.write(response, 404, "TENANT_NOT_FOUND", "Không tìm thấy rạp");
                    return;
                }
                if (fromJwt.isPresent() && !fromJwt.get().equals(resolved.get().id())) {
                    ErrorResponses.write(response, 403, "TENANT_MISMATCH", "Rạp trong yêu cầu không khớp tài khoản");
                    return;
                }
                if (fromJwt.isEmpty() && resolved.get().status() == TenantStatus.LOCKED) {
                    ErrorResponses.write(response, 403, "TENANT_LOCKED", "Rạp đang tạm ngưng bán vé trực tuyến");
                    return;
                }
                tenant = resolved.get().id();
            }
            if (tenant != null) {
                TenantContext.set(tenant);
            }
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            LogFields.clear();
        }
    }

    private Optional<UUID> jwtTenant() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            String tid = jwt.getToken().getClaimAsString(JwtClaimNames.TID);
            if (tid != null && !tid.isBlank()) {
                return Optional.of(UUID.fromString(tid));
            }
        }
        return Optional.empty();
    }
}
