package com.cinema.booking.hold;

import com.cinema.common.crypto.Hashes;

public final class HoldTokens {

    private HoldTokens() {
    }

    public static String newToken() {
        return Hashes.randomToken();
    }

    public static String hash(String token) {
        return Hashes.sha256Hex(token);
    }
}
