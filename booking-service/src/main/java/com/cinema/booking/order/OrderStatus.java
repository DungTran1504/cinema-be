package com.cinema.booking.order;

/** REFUND_PENDING: rạp đã hủy vé, cổng chưa hoàn xong. REFUNDED mà paid_at trống là đơn không giữ được ghế. */
public enum OrderStatus {
    PENDING_PAYMENT, PAID, EXPIRED, CANCELLED, PAID_NO_SEAT, REFUND_PENDING, REFUNDED
}
