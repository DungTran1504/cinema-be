package com.cinema.core.tenant;

import com.cinema.common.tenant.TenantContext;
import com.cinema.common.tenant.TenantLockedException;
import com.cinema.common.tenant.TenantStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Rạp bị khóa thì trang quản trị chỉ còn xem. Đọc thẳng DB để có tác dụng ngay, không chờ token cũ hết hạn. */
@Component
class LockedTenantInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private static final Set<String> READS = Set.of("GET", "HEAD");

    private final JdbcClient jdbc;

    LockedTenantInterceptor(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/v1/core/admin/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!READS.contains(request.getMethod()) && TenantContext.current().filter(this::locked).isPresent()) {
            throw new TenantLockedException();
        }
        return true;
    }

    private boolean locked(UUID tenantId) {
        return jdbc.sql("select count(*) from tenant where id = ? and status = ?").params(tenantId, TenantStatus.LOCKED.name())
                .query(Long.class).single() > 0;
    }
}
