package com.cinema.booking.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class BookingTenantResolverCacheTest extends BookingTestBase {

    @Autowired
    BookingTenantResolver resolver;

    @Test
    void unknownOrMalformedSlugsAreNotCached() {
        int before = resolver.cacheSize();
        for (int i = 0; i < 50; i++) {
            assertThat(resolver.bySlug("khong-co-" + UUID.randomUUID().toString().substring(0, 8))).isEmpty();
        }
        assertThat(resolver.bySlug("x".repeat(5000))).isEmpty();
        assertThat(resolver.cacheSize()).isEqualTo(before);
    }
}
