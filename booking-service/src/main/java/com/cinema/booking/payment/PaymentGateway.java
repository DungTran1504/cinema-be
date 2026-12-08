package com.cinema.booking.payment;

public interface PaymentGateway {

    CreatedPayment create(PaymentRequest request);

    GatewayPayment get(String merchantCode, String secret, String paymentId);

    void refund(String merchantCode, String secret, String paymentId);
}
