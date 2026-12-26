package com.cinema.core.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.tenant.ResolvedTenant;
import com.cinema.core.support.CoreTestBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CoreTenantResolverCacheTest extends CoreTestBase {

    @Autowired
    CoreTenantResolver resolver;

    @Test
    void unknownOrMalformedSlugsAreNotCached() {
        int before = resolver.cacheSize();
        for (int i = 0; i < 50; i++) {
            assertThat(resolver.bySlug("khong-co-" + UUID.randomUUID().toString().substring(0, 8))).isEmpty();
        }
        assertThat(resolver.bySlug("x".repeat(5000))).isEmpty();
        assertThat(resolver.bySlug("../etc")).isEmpty();
        assertThat(resolver.cacheSize()).isEqualTo(before);
    }

    @Test
    void existingSlugIsResolved() {
        var t = newTenant();
        assertThat(resolver.bySlug(t.slug())).contains(new ResolvedTenant(t.id(), t.slug()));
    }
}
