package com.cinema.core.media;

import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.security.Access;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class MediaService {

    public static final long MAX_BYTES = 2L * 1024 * 1024;
    private static final Set<String> TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    public record Stored(String contentType, byte[] bytes) {
    }

    private final JdbcClient jdbc;

    public MediaService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Đường dẫn công khai của ảnh. */
    public static String url(UUID id) {
        return "/api/v1/core/public/media/" + id;
    }

    public UUID store(String contentType, byte[] bytes) {
        Access.requireAny(Access.MANAGERS);
        return store(TenantContext.require(), contentType, bytes);
    }

    /** Bên gọi tự kiểm quyền với rạp này. */
    public UUID store(UUID tenantId, String contentType, byte[] bytes) {
        if (contentType == null || !TYPES.contains(contentType)) {
            throw invalid("Chỉ nhận ảnh JPEG, PNG hoặc WebP");
        }
        if (bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw invalid("Ảnh tối đa 2 MB");
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into media (id, tenant_id, content_type, bytes) values (?, ?, ?, ?)")
                .params(id, tenantId, contentType, bytes).update();
        return id;
    }

    public Optional<Stored> load(UUID id) {
        return jdbc.sql("select content_type, bytes from media where id = ?").param(id)
                .query((rs, i) -> new Stored(rs.getString("content_type"), rs.getBytes("bytes"))).optional();
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, Map.of("fields", Map.of("file", message)));
    }
}
