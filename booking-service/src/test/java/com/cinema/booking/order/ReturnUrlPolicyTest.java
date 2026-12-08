package com.cinema.booking.order;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cinema.booking.config.BookingProperties;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReturnUrlPolicyTest {

    @Test
    void prefixWithoutTrailingSlashRejectedAtStartup() {
        // "https://rap.vn" cho lọt "https://rap.vn.evil.com/..."
        assertThatThrownBy(() -> new ReturnUrlPolicy(new BookingProperties("http://x", List.of("https://rap.vn"))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prefixesEndingWithSlashAccepted() {
        assertThatCode(() -> new ReturnUrlPolicy(new BookingProperties("http://x",
                List.of("https://{slug}.rap.vn/", "cinemaapp://")))).doesNotThrowAnyException();
    }
}
