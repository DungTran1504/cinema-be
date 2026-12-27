package com.cinema.common.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.http.HttpStatus;

/**
 * Giờ gửi của lời gọi nội bộ. core-api thôi chờ sau 5 giây rồi đẩy lại bản cũ, nên bên nhận không được ghi lời gọi đã quá hạn;
 * bớt 1 giây cho lúc ghi và lệch đồng hồ.
 */
public final class SentAt {

    public static final String HEADER = "X-Sent-At";

    private static final Duration LIMIT = Duration.ofSeconds(4);

    private SentAt() {
    }

    /** Gọi trong giao dịch, ngay trước khi ghi: thời gian chờ kết nối DB cũng phải tính. {@code null} (bên gọi bản cũ) thì cho qua. */
    public static void requireFresh(Instant sentAt, Clock clock) {
        if (sentAt != null && sentAt.plus(LIMIT).isBefore(clock.instant())) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CALL_EXPIRED", "Lời gọi tới quá muộn, bên gọi đã thôi chờ");
        }
    }
}
