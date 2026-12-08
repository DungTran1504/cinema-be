package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.testsupport.TestHttp;
import com.cinema.testsupport.TestResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class StaffApiTest extends CoreTestBase {

    TenantFixture tenant;
    UUID cinema1;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
        cinema1 = createCinema(tenant.ownerToken(), "Cụm 1");
    }

    private TestResponse createStaff(String email, List<String> roles, List<UUID> cinemas) {
        return http.post("/api/v1/core/admin/staff", Map.of("email", email, "name", "Nhân viên", "password", PASSWORD,
                "roles", roles, "cinemaIds", cinemas), TestHttp.bearer(tenant.ownerToken()));
    }

    @Test
    void ownerCreatesCashierWhoCanLogin() {
        String email = unique("thu-ngan") + "@mayxanh.vn";
        assertThat(createStaff(email, List.of("CASHIER"), List.of(cinema1)).status()).isEqualTo(201);
        var login = login(email, PASSWORD);
        assertThat(login.body().path("user").path("cinemaIds").get(0).asString()).isEqualTo(cinema1.toString());
        assertThat(login.body().path("user").path("roles").get(0).asString()).isEqualTo("CASHIER");
    }

    @Test
    void cannotGrantOwnerRole() {
        assertThat(createStaff(unique("x") + "@x.vn", List.of("TENANT_OWNER"), List.of()).code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void cinemaOfOtherTenantRejected() {
        var other = newTenant();
        UUID foreign = createCinema(other.ownerToken(), "Cụm lạ");
        assertThat(createStaff(unique("x") + "@x.vn", List.of("CASHIER"), List.of(foreign)).code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void cashierCannotManageStaff() {
        assertThat(http.get("/api/v1/core/admin/staff", TestHttp.bearer(jwt(tenant, "CASHIER"))).status()).isEqualTo(403);
    }

    @Test
    void listShowsCreatedStaff() {
        String email = unique("soat-ve") + "@mayxanh.vn";
        createStaff(email, List.of("TICKET_CHECKER"), List.of(cinema1));
        var list = http.get("/api/v1/core/admin/staff", TestHttp.bearer(tenant.ownerToken()));
        boolean found = false;
        for (var n : list.body()) {
            found |= n.path("email").asString().equals(email);
        }
        assertThat(found).isTrue();
    }

    @Test
    void deactivatedUserRefreshFailsAndLoginFails() {
        String email = unique("nv") + "@mayxanh.vn";
        UUID id = UUID.fromString(createStaff(email, List.of("CASHIER"), List.of(cinema1)).text("id"));
        var t = login(email, PASSWORD);
        var r = http.patch("/api/v1/core/admin/staff/" + id, Map.of("active", false), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(http.post("/api/v1/core/auth/refresh", Map.of("refreshToken", t.text("refreshToken")), Map.of()).status()).isEqualTo(401);
        assertThat(login(email, PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void patchRolesAndCinemas() {
        UUID id = UUID.fromString(createStaff(unique("nv") + "@x.vn", List.of("CASHIER"), List.of()).text("id"));
        var r = http.patch("/api/v1/core/admin/staff/" + id, Map.of("roles", List.of("CINEMA_MANAGER"), "cinemaIds", List.of(cinema1)),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.body().path("roles").get(0).asString()).isEqualTo("CINEMA_MANAGER");
        assertThat(r.body().path("cinemaIds").get(0).asString()).isEqualTo(cinema1.toString());
    }
}
