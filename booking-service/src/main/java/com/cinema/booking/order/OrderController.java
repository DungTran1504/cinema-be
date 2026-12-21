package com.cinema.booking.order;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/booking/orders")
class OrderController {

    record CreateOrderRequest(UUID holdId, String customerName, String phone, String email, String returnUrl) {
    }

    private final OrderService orders;

    OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    ResponseEntity<OrderView> create(@RequestBody CreateOrderRequest r, @RequestHeader(value = "X-Hold-Token", required = false) String token) {
        var created = orders.createOnline(r.holdId(), token, new CustomerInfo(r.customerName(), r.phone(), r.email()), r.returnUrl());
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).body(created.order());
    }

    @PostMapping("/{id}/cancel")
    OrderView cancel(@PathVariable UUID id, @RequestHeader(value = "X-Hold-Token", required = false) String token) {
        return orders.cancelOnline(id, token);
    }

    @GetMapping("/{id}")
    OrderView get(@PathVariable UUID id, @RequestHeader(value = "X-Hold-Token", required = false) String token) {
        return orders.get(id, token);
    }
}
