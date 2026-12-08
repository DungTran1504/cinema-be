package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.testsupport.TestHttp;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SettingsApiTest extends CoreTestBase {

    TenantFixture tenant;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
    }

    @Test
    void defaultsReturned() {
        var r = http.get("/api/v1/core/admin/settings", TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.body().path("holdMinutes").asInt()).isEqualTo(10);
        assertThat(r.body().path("maxSeatsPerHold").asInt()).isEqualTo(8);
    }

    @Test
    void settingsOutOfRangeRejected() {
        var r = http.put("/api/v1/core/admin/settings", Map.of("holdMinutes", 25, "maxSeatsPerHold", 8, "brandColor", "#FF6600"),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void settingsSyncHoldMinutesToBooking() {
        var r = http.put("/api/v1/core/admin/settings", Map.of("holdMinutes", 12, "maxSeatsPerHold", 6, "brandColor", "#FF6600",
                "logoUrl", "/api/v1/core/public/media/x"), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(bookingSync.last().holdMinutes()).isEqualTo(12);
        assertThat(bookingSync.last().maxSeatsPerHold()).isEqualTo(6);
        assertThat(http.get("/api/v1/core/public/tenant", Map.of("X-Tenant", tenant.slug())).text("brandColor")).isEqualTo("#FF6600");
    }

    @Test
    void managerCannotChangeSettings() {
        var r = http.put("/api/v1/core/admin/settings", Map.of("holdMinutes", 12, "maxSeatsPerHold", 6),
                TestHttp.bearer(jwt(tenant, "CINEMA_MANAGER")));
        assertThat(r.status()).isEqualTo(403);
    }
}
