package com.cinema.core.auth;

import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Chặn dò mật khẩu: tối đa 5 lần sai mỗi email+IP và 30 lần sai mỗi IP trong 15 phút. */
@Component
class LoginThrottle {

    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_PER_EMAIL_IP = 5;
    static final int MAX_PER_IP = 30;

    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate ownTx;

    LoginThrottle(JdbcClient jdbc, Clock clock, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.clock = clock;
        // Lần sai phải được ghi dù giao dịch đăng nhập rollback.
        this.ownTx = new TransactionTemplate(txManager);
        this.ownTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    void check(String email, String ip) {
        var since = Sql.ts(clock.instant().minus(WINDOW));
        long byPair = jdbc.sql("select count(*) from login_failure where email = ? and ip = ? and at > ?").params(email, ip, since)
                .query(Long.class).single();
        long byIp = jdbc.sql("select count(*) from login_failure where ip = ? and at > ?").params(ip, since).query(Long.class).single();
        if (byPair >= MAX_PER_EMAIL_IP || byIp >= MAX_PER_IP) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Đăng nhập sai quá nhiều lần, vui lòng thử lại sau 15 phút");
        }
    }

    void failed(String email, String ip) {
        ownTx.executeWithoutResult(s -> {
            jdbc.sql("insert into login_failure (id, email, ip, at) values (?, ?, ?, ?)")
                    .params(UUID.randomUUID(), email, ip, Sql.ts(clock.instant())).update();
            jdbc.sql("delete from login_failure where at < ?").param(Sql.ts(clock.instant().minus(Duration.ofDays(1)))).update();
        });
    }

    /** Mọi IP: mật khẩu vừa đổi thì các lần sai trước đó hết nghĩa. */
    void forget(String email) {
        jdbc.sql("delete from login_failure where email = ?").param(email).update();
    }

    void succeeded(String email, String ip) {
        jdbc.sql("delete from login_failure where email = ? and ip = ?").params(email, ip).update();
    }
}
