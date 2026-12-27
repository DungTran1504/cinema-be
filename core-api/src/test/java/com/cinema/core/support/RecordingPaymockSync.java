package com.cinema.core.support;

import com.cinema.common.web.ApiException;
import com.cinema.core.sync.PaymockStats;
import com.cinema.core.sync.PaymockSync;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.HttpStatus;

public class RecordingPaymockSync implements PaymockSync {

    private final Map<String, String> secrets = new ConcurrentHashMap<>();
    /** Còn bao nhiêu lời gọi nữa thì tới lời gọi hỏng; 0 là không có. */
    private final AtomicInteger untilFailure = new AtomicInteger();
    private volatile boolean loseNextReply;
    private final AtomicReference<Runnable> beforeStats = new AtomicReference<>();
    private volatile PaymockStats stats;
    private volatile boolean statsDown;

    public void reset() {
        secrets.clear();
        untilFailure.set(0);
        loseNextReply = false;
        beforeStats.set(null);
        stats = new PaymockStats(null, false, Map.of());
        statsDown = false;
    }

    public void stats(PaymockStats value) {
        stats = value;
    }

    /** Mọi lần hỏi số liệu từ đây tới reset() đều không có phản hồi. */
    public void statsDown() {
        statsDown = true;
    }

    /** Chạy một lần ở đầu stats. */
    public void beforeStats(Runnable action) {
        beforeStats.set(action);
    }

    @Override
    public PaymockStats stats() {
        Runnable action = beforeStats.getAndSet(null);
        if (action != null) {
            action.run();
        }
        if (statsDown) {
            throw failed();
        }
        return stats;
    }

    /** Lời gọi thứ {@code n} tính từ bây giờ không tới được payment-mock. */
    public void failAt(int n) {
        untilFailure.set(n);
    }

    /** Lời gọi kế tiếp payment-mock làm xong nhưng phản hồi không về. */
    public void loseNextReply() {
        loseNextReply = true;
    }

    @Override
    public void upsertMerchant(String code, String name, String secret) {
        if (untilFailure.getAndUpdate(n -> Math.max(0, n - 1)) == 1) {
            throw failed();
        }
        secrets.put(code, secret);
        if (loseNextReply) {
            loseNextReply = false;
            throw failed();
        }
    }

    private static ApiException failed() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "payment-mock không phản hồi");
    }

    public Map<String, String> secrets() {
        return secrets;
    }
}
