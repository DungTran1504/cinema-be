package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.core.support.CoreTestBase;
import com.cinema.testsupport.TestHttp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MediaApiTest extends CoreTestBase {

    TenantFixture tenant;

    @BeforeEach
    void setUp() {
        tenant = newTenant();
    }

    @Test
    void uploadThenServePublicly() {
        byte[] png = new byte[300_000];
        png[0] = (byte) 0x89;
        var up = http.postMultipart("/api/v1/core/admin/media", "poster.png", "image/png", png, TestHttp.bearer(tenant.ownerToken()));
        assertThat(up.status()).isEqualTo(201);
        String url = up.text("url");
        var got = http.get(url, java.util.Map.of());
        assertThat(got.status()).isEqualTo(200);
        assertThat(got.headers().getCacheControl()).contains("immutable");
        assertThat(got.headers().getContentType().toString()).isEqualTo("image/png");
        assertThat(http.getBytes(url)).hasSize(300_000);
    }

    @Test
    void tooLargeRejected() {
        var r = http.postMultipart("/api/v1/core/admin/media", "big.png", "image/png", new byte[3_000_000], TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(400);
    }

    @Test
    void nonMultipartUploadIs400NotServerError() {
        var r = http.post("/api/v1/core/admin/media", java.util.Map.of(), TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.text("code")).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void wrongTypeRejected() {
        var r = http.postMultipart("/api/v1/core/admin/media", "x.gif", "image/gif", new byte[1000], TestHttp.bearer(tenant.ownerToken()));
        assertThat(r.status()).isEqualTo(400);
    }
}
