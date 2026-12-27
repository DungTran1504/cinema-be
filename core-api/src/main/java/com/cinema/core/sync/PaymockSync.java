package com.cinema.core.sync;

public interface PaymockSync {

    void upsertMerchant(String code, String name, String secret);

    PaymockStats stats();
}
