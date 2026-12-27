package com.cinema.core.sync;

import java.util.Map;

/** Trả lời của payment-mock; {@code chaosUrl} trống khi nút vặn sự cố tắt hẳn, {@code webhooks} chỉ có merchant có webhook trong 24 giờ. */
public record PaymockStats(String chaosUrl, boolean chaosOn, Map<String, Webhooks> webhooks) {

    public record Webhooks(long sent, long total) {
    }

    public Webhooks merchant(String merchantCode) {
        return webhooks.getOrDefault(merchantCode, new Webhooks(0, 0));
    }
}
