package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.paymock.support.PaymockTestBase;
import com.cinema.testsupport.BusyPool;
import com.cinema.testsupport.OwnerSql;
import com.cinema.testsupport.TestResponse;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** core-api bỏ cuộc sau 5 giây rồi đẩy lại khóa cũ: khóa mới mà vẫn được ghi thì webhook bị từ chối, rạp không thu được tiền. */
class LateMerchantSyncTest extends PaymockTestBase {

    @Autowired
    DataSource dataSource;

    private TestResponse putSecret(String value, Instant sentAt) {
        var headers = new HashMap<>(internal());
        headers.put("X-Sent-At", sentAt.toString());
        return http.put("/internal/merchants/" + merchant, Map.of("name", "Rạp", "secret", value), headers);
    }

    private String stored() {
        return OwnerSql.string("select secret from paymock.merchant where code = ?", merchant);
    }

    @Test
    void callWithinLimitIsApplied() {
        assertThat(putSecret("moi", clock.instant().minusSeconds(3)).status()).isEqualTo(204);
        assertThat(stored()).isEqualTo("moi");
    }

    @Test
    void lateCallIsRejected() {
        var r = putSecret("moi", clock.instant().minusSeconds(5));
        assertThat(r.status()).isEqualTo(503);
        assertThat(r.code()).isEqualTo("CALL_EXPIRED");
        assertThat(stored()).isEqualTo(secret);
    }

    @Test
    void callThatWaitedForConnectionIsRejected() throws Exception {
        var hikari = dataSource.unwrap(HikariDataSource.class);
        Instant sentAt = clock.instant();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var busy = new BusyPool(dataSource, hikari.getMaximumPoolSize());
            var reply = pool.submit(() -> putSecret("moi", sentAt));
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
        assertThat(stored()).isEqualTo(secret);
    }
}
