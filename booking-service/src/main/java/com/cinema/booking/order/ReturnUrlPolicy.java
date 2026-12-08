package com.cinema.booking.order;

import com.cinema.booking.config.BookingProperties;
import com.cinema.common.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Chỉ cho cổng thanh toán quay về địa chỉ của chính rạp (chống chuyển hướng sang trang giả). */
@Component
public class ReturnUrlPolicy {

    private final BookingProperties props;

    public ReturnUrlPolicy(BookingProperties props) {
        // Thiếu "/" cuối thì "https://rap.vn" cho lọt cả "https://rap.vn.evil.com".
        for (String p : props.allowedReturnUrlPrefixes()) {
            if (!p.endsWith("/")) {
                throw new IllegalStateException("cinema.booking.allowed-return-url-prefixes phải kết thúc bằng '/': " + p);
            }
        }
        this.props = props;
    }

    public void check(String url, String tenantSlug) {
        boolean ok = url != null && props.allowedReturnUrlPrefixes().stream()
                .map(p -> p.replace("{slug}", tenantSlug))
                .anyMatch(url::startsWith);
        if (!ok) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RETURN_URL_NOT_ALLOWED", "Địa chỉ quay về không hợp lệ");
        }
    }
}
