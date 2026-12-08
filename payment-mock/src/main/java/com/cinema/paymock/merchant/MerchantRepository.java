package com.cinema.paymock.merchant;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class MerchantRepository {

    public record Merchant(String code, String name, String secret) {
    }

    private final JdbcClient jdbc;

    public MerchantRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void upsert(String code, String name, String secret) {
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
