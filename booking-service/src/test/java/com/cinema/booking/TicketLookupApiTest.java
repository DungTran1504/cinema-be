package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.booking.config.RedisGuard;
import com.cinema.booking.ticket.LookupRateLimiter;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class TicketLookupApiTest extends BookingTestBase {

    @ParameterizedTest
    @ValueSource(strings = {"0901 234 567", "+84901234567", "84-901-234-567"})
    void lookupMatchesPhoneInAnyFormat(String phone) {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var r = http.post("/api/v1/booking/tickets/lookup", Map.of("code", o.text("code"), "phone", phone), t.header());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("id")).isEqualTo(o.text("id"));
        assertThat(r.text("qr")).startsWith("O.");
    }

    @Test
    void wrongPhoneIs404() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        assertThat(http.post("/api/v1/booking/tickets/lookup", Map.of("code", o.text("code"), "phone", "0911111111"), t.header()).status())
                .isEqualTo(404);
    }

    @Test
    void otherTenantCannotLookup() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var other = tenant();
        assertThat(http.post("/api/v1/booking/tickets/lookup", Map.of("code", o.text("code"), "phone", "0901234567"), other.header()).status())
                .isEqualTo(404);
    }

    private com.cinema.testsupport.TestResponse lookupFrom(TenantRef t, String ip, String code) {
        return http.post("/api/v1/booking/tickets/lookup", Map.of("code", code, "phone", "0901234567"),
                Map.of("X-Tenant", t.slug(), "X-Forwarded-For", ip));
    }

    @Test
    void eleventhLookupFromSameIpIs429() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        String ip = "203.0.113." + (1 + (int) (Math.random() * 200));
        for (int i = 0; i < 10; i++) {
            assertThat(lookupFrom(t, ip, "AAAAAAAA").status()).isEqualTo(404);
        }
        var r = lookupFrom(t, ip, o.text("code"));
        assertThat(r.status()).isEqualTo(429);
        assertThat(r.code()).isEqualTo("RATE_LIMITED");
        String other = "198.51.100." + (1 + (int) (Math.random() * 200));
        assertThat(lookupFrom(t, other, o.text("code")).status()).isEqualTo(200);
    }

    @Test
    void lookupCodeIsCaseAndSpaceInsensitive() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var o = paidOnlineOrder(t, st, st.seat(1));
        var r = http.post("/api/v1/booking/tickets/lookup",
                Map.of("code", "  " + o.text("code").toLowerCase() + " ", "phone", "0901234567"), t.header());
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.text("id")).isEqualTo(o.text("id"));
    }

    @Test
    void lookupLimiterAllowsWhenRedisDown() {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", 1));
        factory.afterPropertiesSet();
        var limiter = new LookupRateLimiter(new StringRedisTemplate(factory), List.of(), Clock.systemUTC(), new RedisGuard());
        assertThat(limiter.allow("203.0.113.9")).isTrue();
        factory.destroy();
    }
}
