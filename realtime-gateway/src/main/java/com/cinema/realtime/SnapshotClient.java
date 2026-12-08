package com.cinema.realtime;

import java.util.Optional;
import java.util.UUID;

public interface SnapshotClient {

    /** JSON ảnh chụp sơ đồ ghế (dạng SeatMapSnapshot của booking), rỗng nếu không có suất. */
    Optional<String> snapshotJson(UUID showtimeId);
}
