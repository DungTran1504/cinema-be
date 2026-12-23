package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.hold.HoldOwner;
import com.cinema.booking.hold.HoldService;
import com.cinema.booking.seatmap.ShowtimeLock;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestHttp;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class HoldConcurrencyTest extends BookingTestBase {

    @Autowired
    HoldService holds;
    @Autowired
    ShowtimeLock lock;
    @Autowired
    TransactionTemplate tx;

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
                        holds.create(st.showtimeId(), List.of(st.seat(1)), new HoldOwner.Online(null), null);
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
                        holds.create(st.showtimeId(), List.of(st.seat(a), st.seat(b)), new HoldOwner.Online(null), null);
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

    @Test
    void takenSeatIsRejectedWithoutWaitingForShowtimeLock() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 10);
        TenantContext.set(t.id());
        try {
            holds.create(st.showtimeId(), List.of(st.seat(1)), new HoldOwner.Online(null), null);
        } finally {
            TenantContext.clear();
        }
        // Một giao dịch khác giữ khóa suất 3 giây (như hàng đợi giữ ghế ở E1).
        CountDownLatch locked = new CountDownLatch(1);
        Thread holder = Thread.ofVirtual().start(() -> {
            TenantContext.set(t.id());
            try {
                tx.executeWithoutResult(s -> {
                    lock.lock(st.showtimeId());
                    locked.countDown();
                    sleep(Duration.ofSeconds(3));
                });
            } finally {
                TenantContext.clear();
            }
        });
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        TenantContext.set(t.id());
        long start = System.nanoTime();
        String code;
        try {
            holds.create(st.showtimeId(), List.of(st.seat(1), st.seat(2)), new HoldOwner.Online(null), null);
            code = "OK";
        } catch (ApiException e) {
            code = e.getCode();
        } finally {
            TenantContext.clear();
        }
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        holder.join();
        assertThat(code).isEqualTo("SEAT_UNAVAILABLE");
        assertThat(took).isLessThan(Duration.ofSeconds(1));
    }

    @Test
    void sameClientHoldIdOnTwoShowtimesAtOnceGivesOneHold() throws Exception {
        var t = tenant();
        var a = openShowtime(t, 4);
        var b = openShowtime(t, 4);
        UUID cashier = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            UUID x = UUID.randomUUID();
            int seat = i % 4 + 1;
            Queue<Integer> codes = new ConcurrentLinkedQueue<>();
            CountDownLatch start = new CountDownLatch(1);
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                for (var st : List.of(a, b)) {
                    pool.submit(() -> {
                        start.await();
                        codes.add(asCashier(t, cashier, "", Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(st.seat(seat)), "holdId", x)));
                        return null;
                    });
                }
                start.countDown();
            }
            assertThat(codes).containsExactlyInAnyOrder(201, 409);
            assertThat(OwnerSql.count("select count(*) from seat_inventory where hold_id = ?", x)).isEqualTo(1);
            http.delete("/api/v1/booking/holds/" + x, TestHttp.bearer(cashierJwt(t, cashier)));
        }
    }

    @Test
    void clientHoldIdRacesWithOtherChangesWithoutDeadlock() throws Exception {
        var t = tenant();
        var st = openShowtime(t, 40);
        UUID cashier = UUID.randomUUID();
        Queue<Object> unexpected = new ConcurrentLinkedQueue<>();
        for (int round = 0; round < 8; round++) {
            UUID x = UUID.randomUUID();
            UUID first = st.seat(round * 4 + 1);
            UUID second = st.seat(round * 4 + 2);
            Map<String, Object> create = Map.of("showtimeId", st.showtimeId(), "seatIds", List.of(first), "holdId", x);
            assertThat(asCashier(t, cashier, "", create)).isEqualTo(201);
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<Integer>> calls = List.of(
                    () -> asCashier(t, cashier, "", create),
                    () -> asCashier(t, cashier, "/" + x + "/seats", Map.of("seatIds", List.of(second))),
                    () -> http.delete("/api/v1/booking/holds/" + x, TestHttp.bearer(cashierJwt(t, cashier))).status(),
                    () -> http.post("/api/v1/booking/counter/orders", Map.of("holdId", x, "paymentMethod", "CASH"),
                            TestHttp.bearer(cashierJwt(t, cashier))).status(),
                    () -> {
                        TenantContext.set(t.id());
                        try {
                            holds.releaseExpired(st.showtimeId());
                            return 200;
                        } finally {
                            TenantContext.clear();
                        }
                    });
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < 20; i++) {
                    var call = calls.get(i % calls.size());
                    pool.submit(() -> {
                        try {
                            start.await();
                            int code = call.call();
                            if (!List.of(200, 201, 204, 409, 410).contains(code)) {
                                unexpected.add(code);
                            }
                        } catch (Throwable e) {
                            unexpected.add(e);
                        }
                    });
                }
                start.countDown();
            }
        }
        assertThat(unexpected).isEmpty();
    }

    private int asCashier(TenantRef t, UUID cashier, String path, Map<String, Object> body) {
        return http.post("/api/v1/booking/holds" + path, body, TestHttp.bearer(cashierJwt(t, cashier))).status();
    }

    private static void sleep(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
