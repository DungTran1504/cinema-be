package com.cinema.booking.inventory;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Rạp sở hữu một suất, qua hàm showtime_tenant() (endpoint nội bộ chưa có tenant). */
@Component
public class ShowtimeTenants {

    private final JdbcClient jdbc;

    public ShowtimeTenants(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> of(UUID showtimeId) {
        return jdbc.sql("select showtime_tenant(?)").param(showtimeId).query(UUID.class).list().stream().filter(Objects::nonNull).findFirst();
    }
}
