package com.cinema.paymock.chaos;

public record ChaosConfig(long webhookDelayMs, int failureRatePct, int duplicateCount, boolean dropWebhook, boolean outOfOrder,
                          boolean badSignature) {

    public boolean active() {
        return webhookDelayMs > 0 || failureRatePct > 0 || duplicateCount > 0 || dropWebhook || outOfOrder || badSignature;
    }
}
