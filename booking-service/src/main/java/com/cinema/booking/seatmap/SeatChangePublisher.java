package com.cinema.booking.seatmap;

import com.cinema.booking.config.RedisGuard;
import com.cinema.booking.inventory.SeatStatus;
import com.cinema.common.logging.LogFields;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sau commit: xóa cache sơ đồ ghế và phát delta lên kênh Redis seat:{showtimeId}.
 * Chạy trên một luồng riêng (giữ thứ tự, không giữ kết nối DB của request); hàng đầy thì bỏ — client tự đồng bộ theo version.
 */
@Component
public class SeatChangePublisher {

    private static final Logger log = LoggerFactory.getLogger(SeatChangePublisher.class);

    // Ghi version mới nhất (chỉ tăng) rồi xóa cache, trong một lệnh.
    private static final RedisScript<Long> INVALIDATE = RedisScript.of("""
            local v = redis.call('GET', KEYS[2])
            if (not v) or tonumber(v) < tonumber(ARGV[1]) then redis.call('SET', KEYS[2], ARGV[1], 'EX', 60) end
            redis.call('DEL', KEYS[1])
            return 1""", Long.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final MeterRegistry metrics;
    private final RedisGuard guard;
    private final ThreadPoolExecutor executor;

    public SeatChangePublisher(StringRedisTemplate redis, JsonMapper json, MeterRegistry metrics, RedisGuard guard) {
        this.redis = redis;
        this.json = json;
        this.metrics = metrics;
        this.guard = guard;
        this.executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(10_000),
                r -> new Thread(r, "seat-publisher"), (r, ex) -> metrics.counter("booking.publish.dropped").increment());
    }

    @TransactionalEventListener
    public void onChange(SeatsChanged e) {
        // Ra ngoài, ghế đang chờ thanh toán chỉ là "đang giữ".
        var publicChanges = e.changes().stream()
                .map(c -> c.status() == SeatStatus.PENDING_PAYMENT ? new SeatChange(c.seatId(), SeatStatus.HELD, c.heldBy()) : c)
                .toList();
        // Đồng hồ thật (không phải Clock nghiệp vụ): độ trễ đo xuyên tiến trình.
        String payload = json.writeValueAsString(new SeatsChanged(e.showtimeId(), e.version(), publicChanges, System.currentTimeMillis()));
        executor.execute(() -> publish(e, payload));
    }

    private void publish(SeatsChanged e, String payload) {
        LogFields.put(LogFields.SHOWTIME, e.showtimeId());
        try {
            publishNow(e, payload);
        } finally {
            LogFields.clear();
        }
    }

    private void publishNow(SeatsChanged e, String payload) {
        if (!guard.available()) {
            metrics.counter("booking.publish.failures").increment();
            return;
        }
        try {
            redis.execute(INVALIDATE, List.of(SeatMapQuery.cacheKey(e.showtimeId()), SeatMapQuery.versionKey(e.showtimeId())),
                    String.valueOf(e.version()));
            redis.convertAndSend("seat:" + e.showtimeId(), payload);
        } catch (RuntimeException ex) {
            guard.failed();
            metrics.counter("booking.publish.failures").increment();
            log.warn("Không phát được thay đổi ghế suất {}: {}", e.showtimeId(), ex.toString());
        }
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);
    }
}
