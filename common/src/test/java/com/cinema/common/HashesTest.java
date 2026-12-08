package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.crypto.Hashes;
import org.junit.jupiter.api.Test;

class HashesTest {

    @Test
    void sha256HexOfKnownValue() {
        assertThat(Hashes.sha256Hex("abc")).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void randomTokenIs43UrlSafeChars() {
        assertThat(Hashes.randomToken()).matches("[A-Za-z0-9_-]{43}");
    }
}
