package com.cinema.core.tenant;

import com.cinema.common.tenant.TenantContext;
import com.cinema.core.staff.OwnerService;
import com.cinema.core.sync.PaymockStats;
import com.cinema.core.sync.PaymockSync;
import com.cinema.core.sync.PlatformStats;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Các màn của chủ nền tảng. Dịch vụ khác chết thì phần của nó là null, trang vẫn mở được. */
@Service
public class PlatformOverviewService {

    private record Replies(PlatformStats booking, PaymockStats paymock) {
    }

    private record Counts(long rooms, long seats, long accounts, String merchantCode) {
    }

    private final JdbcClient jdbc;
    private final TenantService tenants;
    private final OwnerService owners;
    private final PaymockSync paymockSync;
    private final Clock clock;
    private final TransactionTemplate readTx;

    PlatformOverviewService(JdbcClient jdbc, TenantService tenants, OwnerService owners, PaymockSync paymockSync, Clock clock,
                            PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.tenants = tenants;
        this.owners = owners;
        this.paymockSync = paymockSync;
        this.clock = clock;
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
    }

    public PlatformOverview overview() {
        Instant asOf = clock.instant();
        Replies r = ask();
        PlatformStats booking = r.booking();
        PaymockStats paymock = r.paymock();
        return new PlatformOverview(tenants.list(booking), booking == null ? null : booking.previousTickets(),
                booking == null ? null : booking.payments(), new PlatformOverview.Services(booking != null, paymock != null),
                booking == null ? null : booking.stuck(),
                paymock == null || paymock.chaosUrl() == null ? null : new PlatformOverview.Chaos(paymock.chaosUrl(), paymock.chaosOn()), asOf);
    }

    public TenantDetail detail(UUID id) {
        Replies r = ask();
        // Tài khoản nền tảng không có rạp: đặt rạp trước khi mở giao dịch thì RLS mới cho đọc cụm, phòng, ghế.
        TenantContext.set(id);
        try {
            return readTx.execute(s -> read(id, r));
        } finally {
            TenantContext.clear();
        }
    }

    private TenantDetail read(UUID id, Replies r) {
        TenantView tenant = tenants.view(id, r.booking());
        Counts c = jdbc.sql("""
                        select (select count(*) from room) as rooms, (select count(*) from seat where not broken) as seats,
                               (select count(*) from user_account where tenant_id = m.tenant_id and active) as accounts, m.merchant_code
                        from tenant_merchant m where m.tenant_id = ?""")
                .param(id)
                .query((rs, i) -> new Counts(rs.getLong("rooms"), rs.getLong("seats"), rs.getLong("accounts"), rs.getString("merchant_code")))
                .single();
        return new TenantDetail(tenant, owners.owners(id), jdbc.sql("select name from cinema order by created_at").query(String.class).list(),
                c.rooms(), c.seats(), c.accounts(), r.booking() == null ? null : r.booking().tenant(id).revenue(), c.merchantCode(),
                r.paymock() == null ? null : r.paymock().merchant(c.merchantCode()));
    }

    /** Cùng lúc và ngoài giao dịch: một bên treo thì cả trang chỉ chờ một hạn, không giữ kết nối DB. */
    private Replies ask() {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var paymock = CompletableFuture.supplyAsync(() -> TenantService.orNull("payment-mock", paymockSync::stats), pool);
            return new Replies(tenants.stats(), paymock.join());
        }
    }
}
