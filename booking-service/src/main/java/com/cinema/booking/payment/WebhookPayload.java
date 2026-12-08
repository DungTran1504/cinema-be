package com.cinema.booking.payment;

import java.time.Instant;

public record WebhookPayload(String eventId, String paymentId, String merchantCode, String orderRef, String status, long amount,
                             Instant occurredAt) {
}
