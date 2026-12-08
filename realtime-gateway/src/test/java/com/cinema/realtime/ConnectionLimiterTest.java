package com.cinema.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ConnectionLimiterTest {

    @Test
    void twentyFirstConnectionFromSameIpRejected() {
        var limiter = new ConnectionLimiter(20);
        for (int i = 0; i < 20; i++) {
            assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
        }
        assertThat(limiter.tryAcquire("1.2.3.4")).as("21st").isFalse();
        assertThat(limiter.tryAcquire("5.6.7.8")).isTrue();
    }

    @Test
    void releaseFreesSlot() {
        var limiter = new ConnectionLimiter(20);
        for (int i = 0; i < 20; i++) {
            limiter.tryAcquire("1.2.3.4");
        }
        limiter.release("1.2.3.4");
        assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
    }
}
