package com.cinema.realtime.support;

import com.cinema.realtime.SnapshotClient;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FakeSnapshotClient implements SnapshotClient {

    private final Map<UUID, String> snapshots = new ConcurrentHashMap<>();
    private final Map<UUID, java.util.concurrent.CountDownLatch[]> blocks = new ConcurrentHashMap<>();

    /** Lần lấy ảnh chụp kế tiếp của suất báo {@code entered} rồi chờ {@code release}. */
    public void blockNext(UUID showtimeId, java.util.concurrent.CountDownLatch entered, java.util.concurrent.CountDownLatch release) {
        blocks.put(showtimeId, new java.util.concurrent.CountDownLatch[] {entered, release});
    }

    public void put(UUID showtimeId, long version) {
        snapshots.put(showtimeId, "{\"showtimeId\":\"" + showtimeId + "\",\"version\":" + version
                + ",\"salesStatus\":\"ON_SALE\",\"seats\":[{\"seatId\":\"" + UUID.randomUUID() + "\",\"status\":\"AVAILABLE\"}]}");
    }

    public void clear() {
        snapshots.clear();
    }

    @Override
    public Optional<String> snapshotJson(UUID showtimeId) {
        var block = blocks.remove(showtimeId);
        if (block != null) {
            block[0].countDown();
            try {
                block[1].await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return Optional.ofNullable(snapshots.get(showtimeId));
    }
}
