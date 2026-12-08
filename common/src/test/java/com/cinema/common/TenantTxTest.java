package com.cinema.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.tenant.TenantContext;
import com.cinema.testsupport.CinemaContainers;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = TestApp.class)
@Import(CinemaContainers.class)
class TenantTxTest {

    static final UUID A = UUID.randomUUID();
    static final UUID B = UUID.randomUUID();

    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    @BeforeAll
    static void createRlsTable() throws Exception {
        try (var c = DriverManager.getConnection(CinemaContainers.jdbcUrl(), "cinema_owner", "owner");
             var s = c.createStatement()) {
            s.execute("create table if not exists core.t_rls(tenant_id uuid not null, v text)");
            s.execute("alter table core.t_rls enable row level security");
            s.execute("drop policy if exists tenant_isolation on core.t_rls");
            s.execute("create policy tenant_isolation on core.t_rls using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)");
        }
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    void rowsOfOtherTenantInvisibleInsideTransaction() {
        TenantContext.set(A);
        tx.execute(s -> jdbc.sql("insert into t_rls values (?, 'a')").param(A).update());
        TenantContext.set(B);
        assertThat(count()).isZero();
        TenantContext.set(A);
        assertThat(count()).isEqualTo(1L);
    }

    private long count() {
        Long n = tx.execute(s -> jdbc.sql("select count(*) from t_rls").query(Long.class).single());
        return n == null ? -1 : n;
    }

    @Test
    void insertForOtherTenantRejectedByPolicy() {
        TenantContext.set(A);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                tx.execute(s -> jdbc.sql("insert into t_rls values (?, 'x')").param(B).update()))
            .rootCause().hasMessageContaining("row-level security");
    }
}
