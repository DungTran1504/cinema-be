package com.cinema.booking.counter;

import com.cinema.booking.order.OrderView;
import com.cinema.booking.order.PaymentMethod;
import com.cinema.booking.security.StaffAccess;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CounterController {

    record CounterOrderRequest(UUID holdId, PaymentMethod paymentMethod) {
    }

    private final CounterSaleService sales;

    CounterController(CounterSaleService sales) {
        this.sales = sales;
    }

    @PostMapping("/api/v1/booking/counter/orders")
    @ResponseStatus(HttpStatus.CREATED)
    OrderView create(@RequestBody CounterOrderRequest r) {
        var p = StaffAccess.requireAny(StaffAccess.SELLERS);
        return sales.confirm(r.holdId(), r.paymentMethod(), p.userId());
    }
}
