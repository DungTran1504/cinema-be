package com.cinema.booking.order;

import com.cinema.common.crypto.Hashes;

public final class OrderCodes {

    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private OrderCodes() {
    }

    public static String next() {
        return Hashes.randomCode(ALPHABET, 8);
    }
}
