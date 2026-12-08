package com.cinema.common.tenant;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/** Đặt app.tenant_id cho từng giao dịch để policy RLS của Postgres có hiệu lực. */
public class TenantAwareTransactionManager extends JdbcTransactionManager {

    public TenantAwareTransactionManager(DataSource dataSource) {
        super(dataSource);
    }

    @Override
    protected void prepareTransactionalConnection(Connection con, TransactionDefinition definition) throws SQLException {
        super.prepareTransactionalConnection(con, definition);
        Optional<UUID> tenant = TenantContext.current();
        try (var ps = con.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
            ps.setString(1, tenant.map(UUID::toString).orElse(""));
            ps.execute();
        }
    }
}
