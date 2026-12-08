package com.cinema.booking.payment;

/** status: PENDING | SUCCESS | FAILED | CANCELLED | REFUNDED */
public record GatewayPayment(String paymentId, String status, long amount) {
}
