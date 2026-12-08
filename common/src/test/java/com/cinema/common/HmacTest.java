package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.crypto.Hmac;
import org.junit.jupiter.api.Test;

class HmacTest {

    @Test
    void verifyAcceptsOwnSignature() {
        assertThat(Hmac.verify("k", "O.a", Hmac.sign("k", "O.a"))).isTrue();
    }

    @Test
    void verifyRejectsTamperedData() {
        var s = Hmac.sign("k", "O.a");
        assertThat(Hmac.verify("k", "O.b", s)).isFalse();
    }

    @Test
    void signatureIsBase64UrlWithoutPadding() {
        assertThat(Hmac.sign("k", "data")).matches("[A-Za-z0-9_-]{43}");
    }
}
