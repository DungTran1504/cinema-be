package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.BusyPool;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestResponse;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** core-api bỏ cuộc sau 5 giây rồi đẩy lại bản cũ: lời gọi đã bỏ mà vẫn được ghi thì hai bên lệch nhau. */
@ExtendWith(OutputCaptureExtension.class)
class LateTenantSyncTest extends BookingTestBase {

    @Autowired
    DataSource dataSource;

    private TestResponse lock(TenantRef t, Object sentAt) {
        var headers = new HashMap<>(internal());
        headers.put("X-Sent-At", sentAt.toString());
        return http.put("/internal/tenants/" + t.id(), body(t.id(), t.slug(), t), headers);
    }

    private static Map<String, Object> body(UUID id, String slug, TenantRef t) {
        return Map.of("id", id, "slug", slug, "name", "Rạp", "status", "LOCKED", "holdMinutes", 10, "maxSeatsPerHold", 8,
                "merchantCode", t.merchantCode(), "merchantSecret", t.merchantSecret(), "onlineSalesEnabled", true);
    }

    private static String status(TenantRef t) {
        return OwnerSql.string("select status from tenant_ref where id = ?", t.id());
    }

    @Test
    void callWithinLimitIsApplied() {
        var t = tenant();
        assertThat(lock(t, clock.instant().minusSeconds(3)).status()).isEqualTo(204);
        assertThat(status(t)).isEqualTo("LOCKED");
    }

    @Test
    void lateCallIsRejected(CapturedOutput output) {
        var t = tenant();
        var r = lock(t, clock.instant().minusSeconds(5));
        assertThat(r.status()).isEqualTo(503);
        assertThat(r.code()).isEqualTo("CALL_EXPIRED");
        // Đồng hồ hai máy lệch nhau thì mọi lời gọi đều bị từ chối: phải thấy được trong log.
        assertThat(output).contains("Bỏ lời gọi nội bộ gửi từ 5 giây trước");
        assertThat(status(t)).isEqualTo("ACTIVE");
    }

    /** Tới đúng giờ nhưng phải chờ kết nối DB: đo lúc sắp ghi chứ không đo lúc nhận. */
    @Test
    void callThatWaitedForConnectionIsRejected() throws Exception {
        var t = tenant();
        var hikari = dataSource.unwrap(HikariDataSource.class);
        Instant sentAt = clock.instant();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var busy = new BusyPool(dataSource, hikari.getMaximumPoolSize());
            var reply = pool.submit(() -> lock(t, sentAt));
            try {
                for (int i = 0; i < 200 && hikari.getHikariPoolMXBean().getThreadsAwaitingConnection() == 0; i++) {
                    Thread.sleep(20);
                }
                clock.advance(6, ChronoUnit.SECONDS);
            } finally {
                busy.close();
            }
            assertThat(reply.get(10, TimeUnit.SECONDS).status()).isEqualTo(503);
        }
        assertThat(status(t)).isEqualTo("ACTIVE");
    }

    /** Lần tạo rạp đã bị bỏ tới sau thì không được giành tên miền con của rạp đã tạo lại. */
    @Test
    void lateCreateDoesNotTakeSlug() {
        var t = tenant();
        UUID abandoned = UUID.randomUUID();
        var headers = new HashMap<>(internal());
        headers.put("X-Sent-At", clock.instant().minusSeconds(9).toString());
        var other = new TenantRef(abandoned, t.slug(), t.merchantCode() + "X", "s");
        assertThat(http.put("/internal/tenants/" + abandoned, body(abandoned, t.slug(), other), headers).status()).isEqualTo(503);
        assertThat(OwnerSql.string("select slug from tenant_ref where id = ?", t.id())).isEqualTo(t.slug());
        assertThat(OwnerSql.count("select count(*) from tenant_ref where id = ?", abandoned)).isZero();
    }
}
