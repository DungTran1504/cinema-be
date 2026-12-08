package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.db.Sql;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class SqlTest {

    @Test
    void instantBecomesUtcOffsetDateTime() {
        var ts = Sql.ts(Instant.parse("2026-12-12T12:30:00Z"));
        assertThat(ts.getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(ts.toInstant()).isEqualTo(Instant.parse("2026-12-12T12:30:00Z"));
    }

    @Test
    void nullStaysNull() {
        assertThat(Sql.ts(null)).isNull();
    }
}
