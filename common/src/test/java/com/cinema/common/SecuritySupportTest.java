package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.CinemaSecurity;
import com.cinema.common.security.Role;
import com.cinema.common.web.InternalTokenFilter;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;

class SecuritySupportTest {

    final UUID user = UUID.randomUUID();
    final UUID tenant = UUID.randomUUID();
    final UUID cinema = UUID.randomUUID();

    Jwt jwt(List<String> roles, List<String> cinemas) {
        return Jwt.withTokenValue("t").header("alg", "none").subject(user.toString()).claim("tid", tenant.toString())
                .claim("roles", roles).claim("cinemas", cinemas)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    }

    @Test
    void principalReadsClaims() {
        var p = CinemaPrincipal.from(jwt(List.of("CASHIER"), List.of(cinema.toString())));
        assertThat(p.userId()).isEqualTo(user);
        assertThat(p.tenantId()).isEqualTo(tenant);
        assertThat(p.roles()).containsExactly(Role.CASHIER);
        assertThat(p.canAccessCinema(cinema)).isTrue();
        assertThat(p.canAccessCinema(UUID.randomUUID())).isFalse();
    }

    @Test
    void principalNameIsOptional() {
        assertThat(CinemaPrincipal.from(jwt(List.of("CASHIER"), List.of())).name()).isNull();
        var named = Jwt.withTokenValue("t").header("alg", "none").subject(user.toString()).claim("name", "Lâm Hà").build();
        assertThat(CinemaPrincipal.from(named).name()).isEqualTo("Lâm Hà");
    }

    @Test
    void emptyCinemaScopeMeansAll() {
        assertThat(CinemaPrincipal.from(jwt(List.of("TENANT_OWNER"), List.of())).canAccessCinema(UUID.randomUUID())).isTrue();
    }

    @Test
    void rolesBecomeAuthorities() {
        var auth = CinemaSecurity.jwtAuthenticationConverter().convert(jwt(List.of("CASHIER"), List.of()));
        assertThat(auth.getAuthorities()).extracting(Object::toString).contains("ROLE_CASHIER");
    }

    @Test
    void internalPathWithoutTokenIs401() throws Exception {
        var req = new MockHttpServletRequest("PUT", "/internal/tenants/x");
        req.setRequestURI("/internal/tenants/x");
        var res = new MockHttpServletResponse();
        new InternalTokenFilter("secret").doFilter(req, res, new MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    void encodedInternalPathStillRequiresToken() throws Exception {
        var req = new MockHttpServletRequest("PUT", "/%69nternal/tenants/x");
        req.setRequestURI("/%69nternal/tenants/x");
        var res = new MockHttpServletResponse();
        new InternalTokenFilter("secret").doFilter(req, res, new MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(401);
    }

    @Test
    void validTokenGrantsInternalRole() throws Exception {
        var req = new MockHttpServletRequest("PUT", "/internal/tenants/x");
        req.setRequestURI("/internal/tenants/x");
        req.addHeader("X-Internal-Token", "secret");
        var seen = new java.util.concurrent.atomic.AtomicReference<org.springframework.security.core.Authentication>();
        new InternalTokenFilter("secret").doFilter(req, new MockHttpServletResponse(), new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest r, jakarta.servlet.ServletResponse s) {
                seen.set(org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication());
            }
        });
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThat(seen.get().getAuthorities()).extracting(Object::toString).containsExactly("ROLE_INTERNAL");
    }

    @Test
    void internalPathWithTokenPasses() throws Exception {
        var req = new MockHttpServletRequest("PUT", "/internal/tenants/x");
        req.setRequestURI("/internal/tenants/x");
        req.addHeader("X-Internal-Token", "secret");
        var res = new MockHttpServletResponse();
        new InternalTokenFilter("secret").doFilter(req, res, new MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(200);
    }
}
