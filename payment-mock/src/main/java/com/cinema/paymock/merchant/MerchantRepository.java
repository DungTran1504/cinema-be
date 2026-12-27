package com.cinema.paymock.merchant;

import com.cinema.common.web.SentAt;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class MerchantRepository {

    public record Merchant(String code, String name, String secret) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    public MerchantRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public void upsert(String code, String name, String secret, Instant sentAt) {
        SentAt.requireFresh(sentAt, clock);
        jdbc.sql("""
                insert into merchant (code, name, secret) values (?, ?, ?)
                on conflict (code) do update set name = excluded.name, secret = excluded.secret""")
                .params(code, name, secret).update();
    }

    public Optional<Merchant> find(String code) {
        return jdbc.sql("select code, name, secret from merchant where code = ?").param(code)
                .query((rs, i) -> new Merchant(rs.getString(1), rs.getString(2), rs.getString(3))).optional();
    }
}
