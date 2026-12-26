package com.cinema.paymock.chaos;

public record ChaosConfig(long webhookDelayMs, int failureRatePct, int duplicateCount, boolean dropWebhook, boolean outOfOrder,
                          boolean badSignature) {

    public static final ChaosConfig OFF = new ChaosConfig(0, 0, 0, false, false, false);

    /** Một phần cấu hình; trường null thì giữ nguyên. */
    public record Patch(Long webhookDelayMs, Integer failureRatePct, Integer duplicateCount, Boolean dropWebhook, Boolean outOfOrder,
                        Boolean badSignature) {
    }

    public boolean active() {
        return webhookDelayMs > 0 || failureRatePct > 0 || duplicateCount > 0 || dropWebhook || outOfOrder || badSignature;
    }
}
