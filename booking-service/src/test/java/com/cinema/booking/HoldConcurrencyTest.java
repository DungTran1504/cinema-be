package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.hold.HoldOwner;
import com.cinema.booking.hold.HoldService;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class HoldConcurrencyTest extends BookingTestBase {

    @Autowired
    HoldService holds;

    @Test
    void fiftyConcurrentHoldsOnSameSeatOnlyOneWins() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 10);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        Queue<Throwable> others = new ConcurrentLinkedQueue<>();
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 50; i++) {
                pool.submit(() -> {
                    TenantContext.set(t.id());
                    try {
                        start.await();
                        holds.create(st.showtimeId(), List.of(st.seat(1)), new HoldOwner.Online(null));
                        successes.incrementAndGet();
                    } catch (ApiException e) {
                        if ("SEAT_UNAVAILABLE".equals(e.getCode())) {
                            conflicts.incrementAndGet();
                        } else {
                            others.add(e);
                        }
                    } catch (Throwable e) {
                        others.add(e);
                    } finally {
                        TenantContext.clear();
                    }
                    return null;
                });
            }
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(others).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(49);
    }

    @Test
    void concurrentOverlappingMultiSeatHoldsNeverDeadlock() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 4);
        Queue<Throwable> others = new ConcurrentLinkedQueue<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 20; i++) {
                pool.submit(() -> {
                    TenantContext.set(t.id());
                    try {
                        int a = ThreadLocalRandom.current().nextInt(1, 5);
                        int b = a % 4 + 1;
                        holds.create(st.showtimeId(), List.of(st.seat(a), st.seat(b)), new HoldOwner.Online(null));
                    } catch (ApiException e) {
                        if (!"SEAT_UNAVAILABLE".equals(e.getCode())) {
                            others.add(e);
                        }
                    } catch (Throwable e) {
                        others.add(e);
                    } finally {
                        TenantContext.clear();
                    }
                });
            }
            pool.shutdown();
            assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(others).isEmpty();
    }
}
