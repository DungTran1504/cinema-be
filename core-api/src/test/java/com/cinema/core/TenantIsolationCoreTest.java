package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.core.support.Layouts;
import com.cinema.testsupport.TestHttp;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenantIsolationCoreTest extends CoreTestBase {

    @Test
    void ownerOfTenantBCannotSeeTenantACinema() {
        var a = newTenant();
        var b = newTenant();
        UUID cinemaOfA = createCinema(a.ownerToken(), "Cụm A");
        UUID roomOfA = createRoom(a.ownerToken(), cinemaOfA, Layouts.twoBySix());
        assertThat(http.get("/api/v1/core/admin/rooms/" + roomOfA, TestHttp.bearer(b.ownerToken())).status()).isEqualTo(404);
        assertThat(http.get("/api/v1/core/admin/cinemas", TestHttp.bearer(b.ownerToken())).body().size()).isZero();
    }

    @Test
    void platformListShowsCinemaCount() {
        var a = newTenant();
        createCinema(a.ownerToken(), "Cụm 1");
        createCinema(a.ownerToken(), "Cụm 2");
        var list = http.get("/api/v1/core/platform/tenants", TestHttp.bearer(platform));
        list.body().forEach(n -> {
            if (n.path("id").asString().equals(a.id().toString())) {
                assertThat(n.path("cinemaCount").asLong()).isEqualTo(2L);
            }
        });
    }
}
