package com.cinema.booking.ticket;

import com.cinema.booking.order.OrderView;
import com.cinema.booking.order.OrderViews;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.text.PhoneNumbers;
import com.cinema.common.web.ApiException;
import com.cinema.common.web.ClientIp;
import com.cinema.common.web.IpRanges;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TicketLookupController {

    record LookupRequest(String code, String phone) {
    }

    private final JdbcClient jdbc;
    private final OrderViews views;

    private final LookupRateLimiter limiter;
    private final IpRanges trustedProxies;

    TicketLookupController(JdbcClient jdbc, OrderViews views, LookupRateLimiter limiter, IpRanges trustedProxies) {
        this.jdbc = jdbc;
        this.views = views;
        this.limiter = limiter;
        this.trustedProxies = trustedProxies;
    }

    @PostMapping("/api/v1/booking/tickets/lookup")
    @Transactional(readOnly = true)
    public OrderView lookup(@RequestBody LookupRequest r, HttpServletRequest req) {
        TenantContext.require();
        if (!limiter.allow(ClientIp.from(req::getHeader, req.getRemoteAddr(), trustedProxies))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Bạn tra cứu quá nhiều lần, vui lòng thử lại sau 1 phút");
        }
        UUID id = jdbc.sql("select id from orders where code = ? and phone_normalized = ?")
                .params(r.code() == null ? "" : r.code().trim().toUpperCase(), PhoneNumbers.normalize(r.phone()))
                .query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy vé với mã đơn và số điện thoại này"));
        return views.load(id);
    }
}
