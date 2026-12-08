package com.cinema.common.tenant;

import java.util.Optional;

public interface TenantResolver {

    Optional<ResolvedTenant> bySlug(String slug);
}
