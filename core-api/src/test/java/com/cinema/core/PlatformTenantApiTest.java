package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.tenant.TenantStatus;
import com.cinema.core.support.CoreTestBase;
import com.cinema.core.sync.TenantSyncPayload;
import com.cinema.testsupport.TestHttp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlatformTenantApiTest extends CoreTestBase {

    private List<String> listSlugs() {
        var r = http.get("/api/v1/core/platform/tenants", TestHttp.bearer(platform));
        List<String> slugs = new ArrayList<>();
        r.body().forEach(n -> slugs.add(n.path("slug").asString()));
        return slugs;
    }

    @Test
    void createTenantSyncsToBookingAndPaymockAndCreatesOwner() {
        String slug = unique("may-xanh");
        var r = createTenant("Rạp Mây Xanh", slug, slug + "@mayxanh.vn");
        assertThat(r.status()).isEqualTo(201);
        assertThat(bookingSync.tenants()).extracting(TenantSyncPayload::slug).contains(slug);
        TenantSyncPayload p = bookingSync.last();
        assertThat(p.holdMinutes()).isEqualTo(10);
        assertThat(p.maxSeatsPerHold()).isEqualTo(8);
        assertThat(p.merchantCode()).matches("M[A-Z0-9]{8}");
        assertThat(paymockSync.secrets()).containsEntry(p.merchantCode(), p.merchantSecret());
        assertThat(login(slug + "@mayxanh.vn", PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void reservedSlugRejected() {
        assertThat(createTenant("X", "admin", unique("x") + "@x.vn").code()).isEqualTo("SLUG_RESERVED");
    }

    @Test
    void invalidSlugRejected() {
        assertThat(createTenant("X", "Rap_A", unique("x") + "@x.vn").code()).isEqualTo("SLUG_INVALID");
    }

    @Test
    void duplicateSlugIs409() {
        String slug = unique("dup");
        createTenant("A", slug, unique("a") + "@a.vn");
        var r = createTenant("B", slug, unique("b") + "@b.vn");
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("SLUG_TAKEN");
    }

    @Test
    void bookingSyncFailureRollsBackTenant() {
        String slug = unique("hai-dang");
        bookingSync.failNext();
        var r = createTenant("Rạp Hải Đăng", slug, slug + "@x.vn");
        assertThat(r.status()).isEqualTo(502);
        assertThat(r.code()).isEqualTo("SYNC_FAILED");
        assertThat(listSlugs()).doesNotContain(slug);
        assertThat(login(slug + "@x.vn", PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void lockTenantSyncsLockedStatus() {
        var t = newTenant();
        var r = http.patch("/api/v1/core/platform/tenants/" + t.id(), Map.of("status", "LOCKED"), TestHttp.bearer(platform));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("status")).isEqualTo("LOCKED");
        assertThat(bookingSync.last().status()).isEqualTo(TenantStatus.LOCKED);
    }

    @Test
    void regenerateMerchantSecretSyncsNewSecret() {
        var t = newTenant();
        String oldSecret = bookingSync.last().merchantSecret();
        var r = http.put("/api/v1/core/platform/tenants/" + t.id() + "/merchant", Map.of("regenerateSecret", true), TestHttp.bearer(platform));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("secret")).isNotEqualTo(oldSecret);
        assertThat(bookingSync.last().merchantSecret()).isEqualTo(r.text("secret"));
        assertThat(paymockSync.secrets()).containsEntry(r.text("merchantCode"), r.text("secret"));
    }

    @Test
    void nonPlatformAdminForbidden() {
        var t = newTenant();
        assertThat(http.get("/api/v1/core/platform/tenants", TestHttp.bearer(t.ownerToken())).status()).isEqualTo(403);
    }

    @Test
    void listIncludesCreatedTenant() {
        var t = newTenant();
        assertThat(listSlugs()).contains(t.slug());
    }
}
