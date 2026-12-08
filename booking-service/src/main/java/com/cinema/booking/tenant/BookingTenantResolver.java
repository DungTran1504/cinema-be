package com.cinema.booking.tenant;

import com.cinema.common.tenant.ResolvedTenant;
import com.cinema.common.tenant.TenantResolver;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
class BookingTenantResolver implements TenantResolver {

    private static final Duration TTL = Duration.ofSeconds(10);

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9](?:[a-z0-9-]{1,30}[a-z0-9])$");

    private record Entry(Optional<ResolvedTenant> tenant, Instant expires) {
    }

    private final TenantRefRepository tenants;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    BookingTenantResolver(TenantRefRepository tenants) {
        this.tenants = tenants;
    }

    @Override
    public Optional<ResolvedTenant> bySlug(String slug) {
        if (slug == null || !SLUG.matcher(slug).matches()) {
            return Optional.empty();
        }
        Instant now = Clock.systemUTC().instant();
        Entry e = cache.get(slug);
        if (e != null && e.expires().isAfter(now)) {
            return e.tenant();
        }
        Optional<ResolvedTenant> t = tenants.bySlug(slug).map(r -> new ResolvedTenant(r.id(), r.slug(), r.status()));
        // Không cache kết quả "không có" để slug rác không làm phình bộ nhớ.
        t.ifPresent(found -> cache.put(slug, new Entry(t, now.plus(TTL))));
        return t;
    }

    int cacheSize() {
        return cache.size();
    }
}
