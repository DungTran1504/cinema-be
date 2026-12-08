package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.text.PhoneNumbers;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumbersTest {

    @ParameterizedTest
    @ValueSource(strings = {"0901 234 567", "+84901234567", "84-901-234-567", "0901.234.567"})
    void normalizesVietnamesePhone(String in) {
        assertThat(PhoneNumbers.normalize(in)).isEqualTo("0901234567");
    }
}
