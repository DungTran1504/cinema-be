package com.cinema.core.tenant;

import com.cinema.common.web.ApiException;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

public final class SlugRules {

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9](?:[a-z0-9-]{1,30}[a-z0-9])$");
    private static final Set<String> RESERVED = Set.of("admin", "platform", "pay", "api", "ws", "www", "grafana", "mail");

    private SlugRules() {
    }

    public static void validate(String slug) {
        if (slug != null && RESERVED.contains(slug)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SLUG_RESERVED", "Tên miền con này đã được dành riêng");
        }
        if (slug == null || !SLUG.matcher(slug).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SLUG_INVALID", "Tên miền con chỉ gồm chữ thường, số và dấu gạch ngang (3–32 ký tự)");
        }
    }
}
