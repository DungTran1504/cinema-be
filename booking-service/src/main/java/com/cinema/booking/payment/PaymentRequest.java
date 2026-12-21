package com.cinema.booking.payment;

public record PaymentRequest(String merchantCode, String secret, String orderRef, long amount, String returnUrl, String ipnUrl,
                             int expiresInSeconds, String orderCode, String description) {
}
