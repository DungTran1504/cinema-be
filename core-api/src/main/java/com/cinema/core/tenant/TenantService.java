package com.cinema.core.tenant;

import com.cinema.common.crypto.Hashes;
import com.cinema.common.tenant.TenantStatus;
import com.cinema.common.web.ApiException;
import com.cinema.core.auth.PasswordRules;
import com.cinema.core.auth.UserAccounts;
import com.cinema.core.sync.BookingSync;
import com.cinema.core.sync.PaymockSync;
import com.cinema.core.sync.TenantSyncPayload;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantService {

    private static final String CODE_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private final JdbcClient jdbc;
    private final UserAccounts users;
    private final PasswordEncoder passwords;
    private final BookingSync bookingSync;
    private final PaymockSync paymockSync;
    private final CinemaCounts cinemaCounts;

    public TenantService(JdbcClient jdbc, UserAccounts users, PasswordEncoder passwords, BookingSync bookingSync,
                         PaymockSync paymockSync, CinemaCounts cinemaCounts) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwords = passwords;
        this.bookingSync = bookingSync;
        this.paymockSync = paymockSync;
        this.cinemaCounts = cinemaCounts;
    }

    @Transactional
    public TenantView create(CreateTenantRequest r) {
        SlugRules.validate(r.slug());
        PasswordRules.problem(r.ownerPassword()).ifPresent(reason -> {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mật khẩu chưa hợp lệ",
                    Map.of("fields", Map.of("ownerPassword", reason)));
        });
        if (jdbc.sql("select count(*) from tenant where slug = ?").param(r.slug()).query(Long.class).single() > 0) {
            throw slugTaken();
        }
        if (users.emailExists(r.ownerEmail())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Email đã được dùng",
                    Map.of("fields", Map.of("ownerEmail", "đã tồn tại")));
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("insert into tenant (id, name, slug, brand_color, logo_url) values (?, ?, ?, ?, ?)")
                    .params(id, r.name(), r.slug(), r.brandColor(), r.logoUrl()).update();
        } catch (DuplicateKeyException e) {
            throw slugTaken();
        }
        users.insert(UUID.randomUUID(), id, r.ownerEmail(), r.ownerName(), passwords.encode(r.ownerPassword()),
                List.of("TENANT_OWNER"), List.of());
        String code = "M" + Hashes.randomCode(CODE_ALPHABET, 8);
        jdbc.sql("insert into tenant_merchant (tenant_id, merchant_code, secret) values (?, ?, ?)")
                .params(id, code, Hashes.randomToken()).update();
        syncAll(id);
        return view(id);
    }

    @Transactional
    public TenantView update(UUID id, UpdateTenantRequest r) {
        requireExists(id);
        if (r.name() != null) {
            jdbc.sql("update tenant set name = ? where id = ?").params(r.name(), id).update();
        }
        if (r.status() != null) {
            jdbc.sql("update tenant set status = ? where id = ?").params(r.status().name(), id).update();
        }
        if (r.brandColor() != null) {
            jdbc.sql("update tenant set brand_color = ? where id = ?").params(r.brandColor(), id).update();
        }
        if (r.logoUrl() != null) {
            jdbc.sql("update tenant set logo_url = ? where id = ?").params(r.logoUrl(), id).update();
        }
        syncTenant(id);
        return view(id);
    }

    @Transactional
    public MerchantView setMerchant(UUID id, boolean regenerateSecret) {
        requireExists(id);
        if (regenerateSecret) {
            jdbc.sql("update tenant_merchant set secret = ? where tenant_id = ?").params(Hashes.randomToken(), id).update();
        }
        syncAll(id);
        TenantSyncPayload p = payload(id);
        return new MerchantView(p.merchantCode(), p.merchantSecret());
    }

    @Transactional(readOnly = true)
    public List<TenantView> list() {
        Map<UUID, Long> tickets;
        try {
            tickets = bookingSync.ticketsThisMonth();
        } catch (RuntimeException e) {
            tickets = null;
        }
        Map<UUID, Long> counts = cinemaCounts.all();
        Map<UUID, Long> t = tickets == null ? null : new HashMap<>(tickets);
        return jdbc.sql("select * from tenant order by created_at").query((rs, i) -> {
            UUID id = rs.getObject("id", UUID.class);
            return new TenantView(id, rs.getString("name"), rs.getString("slug"), rs.getString("status"),
                    rs.getString("logo_url"), rs.getString("brand_color"), rs.getInt("hold_minutes"),
                    rs.getInt("max_seats_per_hold"), counts.getOrDefault(id, 0L), t == null ? null : t.getOrDefault(id, 0L));
        }).list();
    }

    @Transactional(readOnly = true)
    public TenantView view(UUID id) {
        return list().stream().filter(v -> v.id().equals(id)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy rạp"));
    }

    /** Đẩy cấu hình rạp (trạng thái, thời gian giữ ghế, merchant) sang booking-service. */
    public void syncTenant(UUID id) {
        bookingSync.upsertTenant(payload(id));
    }

    public TenantSyncPayload payload(UUID id) {
        return jdbc.sql("""
                        select t.id, t.slug, t.name, t.status, t.hold_minutes, t.max_seats_per_hold, m.merchant_code, m.secret,
                               t.online_sales_enabled
                        from tenant t join tenant_merchant m on m.tenant_id = t.id where t.id = ?""")
                .param(id)
                .query((rs, i) -> new TenantSyncPayload(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        TenantStatus.valueOf(rs.getString("status")), rs.getInt("hold_minutes"), rs.getInt("max_seats_per_hold"),
                        rs.getString("merchant_code"), rs.getString("secret"), rs.getBoolean("online_sales_enabled")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy rạp"));
    }

    private void syncAll(UUID id) {
        TenantSyncPayload p = payload(id);
        paymockSync.upsertMerchant(p.merchantCode(), p.name(), p.merchantSecret());
        bookingSync.upsertTenant(p);
    }

    private void requireExists(UUID id) {
        if (jdbc.sql("select count(*) from tenant where id = ?").param(id).query(Long.class).single() == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy rạp");
        }
    }

    private static ApiException slugTaken() {
        return new ApiException(HttpStatus.CONFLICT, "SLUG_TAKEN", "Tên miền con đã có rạp dùng");
    }
}
