package com.cinema.core.support;

import com.cinema.core.sync.PaymockSync;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RecordingPaymockSync implements PaymockSync {

    private final Map<String, String> secrets = new ConcurrentHashMap<>();

    public void reset() {
        secrets.clear();
    }

    @Override
    public void upsertMerchant(String code, String name, String secret) {
        secrets.put(code, secret);
    }

    public Map<String, String> secrets() {
        return secrets;
    }
}
