package com.cinema.core.auth;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Quy tắc cho mật khẩu do người đặt, dùng chung ở mọi chỗ nhận mật khẩu. */
public final class PasswordRules {

    private static final int MIN_LENGTH = 8;
    /** Dài hơn thì bcrypt ném lỗi. */
    private static final int MAX_BYTES = 72;

    private PasswordRules() {
    }

    /** Lý do không nhận; trống là dùng được. */
    public static Optional<String> problem(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            return Optional.of("tối thiểu " + MIN_LENGTH + " ký tự");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return Optional.of("quá dài, tối đa " + MAX_BYTES + " byte");
        }
        return Optional.empty();
    }
}
