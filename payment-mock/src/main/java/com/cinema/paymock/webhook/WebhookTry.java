package com.cinema.paymock.webhook;

import java.time.Instant;

/** Một lần gửi. {@code result} là mã bên nhận trả lời; không gọi được thì {@code status} trống và {@code result} là tên lỗi. */
public record WebhookTry(Instant at, Integer status, String result) {
}
