package com.cinema.core.tenant;

import com.cinema.common.tenant.ResolvedTenant;
import com.cinema.common.tenant.TenantResolver;
import com.cinema.common.tenant.TenantStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class CoreTenantResolver implements TenantResolver {

    private static final Duration TTL = Duration.ofSeconds(30);

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9](?:[a-z0-9-]{1,30}[a-z0-9])$");

    private record Entry(Optional<ResolvedTenant> tenant, Instant expires) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    CoreTenantResolver(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public Optional<ResolvedTenant> bySlug(String slug) {
        if (slug == null || !SLUG.matcher(slug).matches()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Entry e = cache.get(slug);
        if (e != null && e.expires().isAfter(now)) {
            return e.tenant();
        }
        Optional<ResolvedTenant> t = jdbc.sql("select id, slug, status from tenant where slug = ?").param(slug)
                .query((rs, i) -> new ResolvedTenant(rs.getObject("id", UUID.class), rs.getString("slug"),
                        TenantStatus.valueOf(rs.getString("status"))))
                .optional();
        // Không cache kết quả "không có" để slug rác không làm phình bộ nhớ.
        t.ifPresent(found -> cache.put(slug, new Entry(t, now.plus(TTL))));
        return t;
    }

    int cacheSize() {
        return cache.size();
    }
}
