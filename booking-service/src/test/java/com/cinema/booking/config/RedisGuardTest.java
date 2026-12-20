package com.cinema.booking.config;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class RedisGuardTest {

    final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    final AtomicInteger runs = new AtomicInteger();

    final Supplier<String> broken = () -> {
        runs.incrementAndGet();
        throw new ArithmeticException("/ by zero");
    };

    @BeforeEach
    void attach() {
        appender.start();
        ((Logger) LoggerFactory.getLogger(RedisGuard.class)).addAppender(appender);
    }

    @AfterEach
    void detach() {
        ((Logger) LoggerFactory.getLogger(RedisGuard.class)).detachAppender(appender);
    }

    private List<ILoggingEvent> warns() {
        return appender.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    }

    @Test
    void swallowedErrorLoggedOncePerOpening() {
        var guard = new RedisGuard(60_000);

        assertThat(guard.call(broken, "fallback")).isEqualTo("fallback");
        assertThat(warns()).hasSize(1);
        assertThat(warns().get(0).getFormattedMessage()).contains("ArithmeticException").contains("/ by zero");
        assertThat(warns().get(0).getThrowableProxy()).isNull();

        // Cầu dao đang mở: không chạy op, không log thêm.
        assertThat(guard.call(broken, "fallback")).isEqualTo("fallback");
        assertThat(runs).hasValue(1);
        assertThat(warns()).hasSize(1);
    }

    @Test
    void failureAfterCoolDownLoggedAgain() throws InterruptedException {
        var guard = new RedisGuard(20);

        guard.call(broken, "fallback");
        Thread.sleep(60);
        assertThat(guard.available()).isTrue();
        guard.call(broken, "fallback");

        assertThat(runs).hasValue(2);
        assertThat(warns()).hasSize(2);
    }
}
