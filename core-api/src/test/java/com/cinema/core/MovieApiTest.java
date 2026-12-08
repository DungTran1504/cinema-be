package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.testsupport.TestHttp;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MovieApiTest extends CoreTestBase {

    TenantFixture tenant;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
    }

    @Test
    void createAndListByStatus() {
        createMovie(tenant.ownerToken(), "Hành Tinh Cuối Cùng", 128);
        http.post("/api/v1/core/admin/movies", Map.of("title", "Cuộc Đua Cuối Năm", "durationMinutes", 115, "ageRating", "T16",
                "status", "COMING_SOON"), TestHttp.bearer(tenant.ownerToken()));
        var now = http.get("/api/v1/core/admin/movies?status=NOW_SHOWING", TestHttp.bearer(tenant.ownerToken()));
        assertThat(now.body().size()).isEqualTo(1);
        assertThat(now.body().get(0).path("title").asString()).isEqualTo("Hành Tinh Cuối Cùng");
    }

    @Test
    void invalidAgeRatingRejected() {
        var r = http.post("/api/v1/core/admin/movies", Map.of("title", "X", "durationMinutes", 90, "ageRating", "R"),
                TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void updateMovie() {
        var id = createMovie(tenant.ownerToken(), "Phim A", 90);
        var r = http.put("/api/v1/core/admin/movies/" + id, Map.of("title", "Phim A (bản mới)", "durationMinutes", 95, "ageRating", "P",
                "status", "STOPPED"), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("status")).isEqualTo("STOPPED");
    }
}
