package com.cinema.booking.seatmap;

import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Tăng version suất và phát delta (sau commit) — chỉ khi có ghế đổi. Gọi trong giao dịch đã khóa suất. */
@Component
public class SeatEvents {

    private final ShowtimeLock lock;
    private final ApplicationEventPublisher events;

    public SeatEvents(ShowtimeLock lock, ApplicationEventPublisher events) {
        this.lock = lock;
        this.events = events;
    }

    public void changed(UUID showtimeId, List<SeatChange> changes) {
        if (!changes.isEmpty()) {
            events.publishEvent(new SeatsChanged(showtimeId, lock.next(showtimeId), changes));
        }
    }
}
