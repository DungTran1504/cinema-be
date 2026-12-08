package com.cinema.booking.ticket;

import com.cinema.booking.order.OrderView;
import com.cinema.booking.order.OrderViews;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.text.PhoneNumbers;
import com.cinema.common.web.ApiException;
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

    TicketLookupController(JdbcClient jdbc, OrderViews views) {
        this.jdbc = jdbc;
        this.views = views;
    }

    @PostMapping("/api/v1/booking/tickets/lookup")
    @Transactional(readOnly = true)
    public OrderView lookup(@RequestBody LookupRequest r) {
        TenantContext.require();
        UUID id = jdbc.sql("select id from orders where code = ? and phone_normalized = ?")
                .params(r.code() == null ? "" : r.code().trim().toUpperCase(), PhoneNumbers.normalize(r.phone()))
                .query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy vé với mã đơn và số điện thoại này"));
        return views.load(id);
    }
}
