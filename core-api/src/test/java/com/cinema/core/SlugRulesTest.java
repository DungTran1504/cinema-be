package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cinema.core.tenant.SlugRules;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SlugRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"A-b", "-abc", "ab", "a_b", "abc-"})
    void invalidSlugs(String s) {
        assertThatThrownBy(() -> SlugRules.validate(s)).hasFieldOrPropertyWithValue("code", "SLUG_INVALID");
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "platform", "pay", "grafana", "www", "api", "ws", "mail"})
    void reservedSlugs(String s) {
        assertThatThrownBy(() -> SlugRules.validate(s)).hasFieldOrPropertyWithValue("code", "SLUG_RESERVED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"may-xanh", "rap1", "hai-dang-nha-trang"})
    void validSlugs(String s) {
        assertThatCode(() -> SlugRules.validate(s)).doesNotThrowAnyException();
    }
}
