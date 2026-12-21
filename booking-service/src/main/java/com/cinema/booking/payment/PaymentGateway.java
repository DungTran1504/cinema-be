package com.cinema.booking.payment;

public interface PaymentGateway {

    CreatedPayment create(PaymentRequest request);

    GatewayPayment get(String merchantCode, String secret, String paymentId);

    /** Hủy giao dịch đang chờ; trả trạng thái ở cổng sau khi hủy (SUCCESS nếu khách đã trả kịp). */
    String cancel(String merchantCode, String secret, String paymentId);

    void refund(String merchantCode, String secret, String paymentId);
}
