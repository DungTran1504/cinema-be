package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.tenant.ResolvedTenant;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.tenant.TenantFilter;
import com.cinema.common.tenant.TenantStatus;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class TenantFilterTest {

    static final UUID A = UUID.randomUUID();
    static final UUID B = UUID.randomUUID();
    static final Map<String, ResolvedTenant> TENANTS = Map.of(
            "rap-a", new ResolvedTenant(A, "rap-a", TenantStatus.ACTIVE),
            "rap-b", new ResolvedTenant(B, "rap-b", TenantStatus.LOCKED));

    final TenantFilter filter = new TenantFilter(slug -> Optional.ofNullable(TENANTS.get(slug)));

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(UUID tid) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(UUID.randomUUID().toString())
                .claim("tid", tid.toString()).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private MockHttpServletResponse run(MockHttpServletRequest req, AtomicReference<UUID> seen) throws Exception {
        var res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest r, jakarta.servlet.ServletResponse s) {
                seen.set(TenantContext.current().orElse(null));
            }
        });
        return res;
    }

    @Test
    void headerResolvesTenantForPublicRequest() throws Exception {
        var req = new MockHttpServletRequest();
        req.addHeader("X-Tenant", "rap-a");
        var seen = new AtomicReference<UUID>();
        run(req, seen);
        assertThat(seen.get()).isEqualTo(A);
    }

    @Test
    void headerAndJwtTenantMismatchIs403() throws Exception {
        authenticate(A);
        var req = new MockHttpServletRequest();
        req.addHeader("X-Tenant", "rap-b");
        var res = run(req, new AtomicReference<>());
        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(res.getContentAsString()).contains("\"code\":\"TENANT_MISMATCH\"");
    }

    @Test
    void lockedTenantBlocksPublicRequest() throws Exception {
        var req = new MockHttpServletRequest();
        req.addHeader("X-Tenant", "rap-b");
        var res = run(req, new AtomicReference<>());
        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(res.getContentAsString()).contains("\"code\":\"TENANT_LOCKED\"");
    }

    @Test
    void unknownSlugIs404() throws Exception {
        var req = new MockHttpServletRequest();
        req.addHeader("X-Tenant", "khong-co");
        var res = run(req, new AtomicReference<>());
        assertThat(res.getStatus()).isEqualTo(404);
        assertThat(res.getContentAsString()).contains("\"code\":\"TENANT_NOT_FOUND\"");
    }

    @Test
    void jwtTenantUsedWithoutHeader() throws Exception {
        authenticate(B);
        var seen = new AtomicReference<UUID>();
        var res = run(new MockHttpServletRequest(), seen);
        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(seen.get()).isEqualTo(B);
    }

    @Test
    void contextClearedAfterRequest() throws Exception {
        var req = new MockHttpServletRequest();
        req.addHeader("X-Tenant", "rap-a");
        run(req, new AtomicReference<>());
        assertThat(TenantContext.current()).isEmpty();
    }
}
