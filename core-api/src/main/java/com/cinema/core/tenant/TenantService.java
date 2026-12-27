package com.cinema.core.tenant;

import com.cinema.common.crypto.Hashes;
import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantStatus;
import com.cinema.common.web.ApiException;
import com.cinema.core.auth.PasswordRules;
import com.cinema.core.auth.TempPasswords;
import com.cinema.core.auth.UserAccounts;
import com.cinema.core.media.MediaService;
import com.cinema.core.staff.IssuedStaff;
import com.cinema.core.staff.StaffView;
import com.cinema.core.sync.BookingSync;
import com.cinema.core.sync.PaymockSync;
import com.cinema.core.sync.PlatformStats;
import com.cinema.core.sync.TenantSyncPayload;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TenantService {

    private static final Logger log = LoggerFactory.getLogger(TenantService.class);
    private static final String CODE_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private final JdbcClient jdbc;
    private final UserAccounts users;
    private final PasswordEncoder passwords;
    private final TempPasswords tempPasswords;
    private final MediaService media;
    private final BookingSync bookingSync;
    private final PaymockSync paymockSync;
    private final CinemaCounts cinemaCounts;
    private final TransactionTemplate tx;

    public TenantService(JdbcClient jdbc, UserAccounts users, PasswordEncoder passwords, TempPasswords tempPasswords, MediaService media,
                         BookingSync bookingSync, PaymockSync paymockSync, CinemaCounts cinemaCounts, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwords = passwords;
        this.tempPasswords = tempPasswords;
        this.media = media;
        this.bookingSync = bookingSync;
        this.paymockSync = paymockSync;
        this.cinemaCounts = cinemaCounts;
        this.tx = new TransactionTemplate(txManager);
    }

    // Không @Transactional (update, setLogo cũng vậy): bcrypt và view() đều chậm, không được giữ khóa dòng rạp trong lúc đó.
    public CreatedTenant create(CreateTenantRequest r) {
        SlugRules.validate(r.slug());
        if (r.ownerPassword() != null) {
            PasswordRules.problem(r.ownerPassword()).ifPresent(reason -> {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mật khẩu chưa hợp lệ",
                        Map.of("fields", Map.of("ownerPassword", reason)));
            });
        }
        String tempPassword = r.ownerPassword() == null ? tempPasswords.next() : null;
        String hash = passwords.encode(tempPassword == null ? r.ownerPassword() : tempPassword);
        UUID id = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        tx.executeWithoutResult(s -> {
            try {
                jdbc.sql("insert into tenant (id, name, slug, brand_color, logo_url) values (?, ?, ?, ?, ?)")
                        .params(id, r.name(), r.slug(), r.brandColor(), r.logoUrl()).update();
            } catch (DuplicateKeyException e) {
                throw new ApiException(HttpStatus.CONFLICT, "SLUG_TAKEN", "Tên miền con đã có rạp dùng");
            }
            if (!users.insertStaff(ownerId, id, r.ownerEmail(), r.ownerName(), hash, List.of(Role.TENANT_OWNER.name()), List.of(),
                    tempPassword == null ? null : tempPasswords.expiry())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Email đã được dùng",
                        Map.of("fields", Map.of("ownerEmail", "đã tồn tại")));
            }
            jdbc.sql("insert into tenant_merchant (tenant_id, merchant_code, secret) values (?, ?, ?)")
                    .params(id, "M" + Hashes.randomCode(CODE_ALPHABET, 8), Hashes.randomToken()).update();
            pushAll(payload(id));
        });
        var owner = StaffView.of(users.byId(ownerId).orElseThrow());
        return new CreatedTenant(view(id), new IssuedStaff(owner, tempPassword));
    }

    public TenantView update(UUID id, UpdateTenantRequest r) {
        tx.executeWithoutResult(s -> change(id, () -> {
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
        }));
        if (r.status() != null) {
            log.info("Đổi trạng thái rạp: người làm {}, rạp {}, trạng thái mới {}", CinemaPrincipal.current().userId(), id, r.status());
        }
        return view(id);
    }

    public TenantView setLogo(UUID id, String contentType, byte[] bytes) {
        tx.executeWithoutResult(s -> {
            UUID image = media.store(id, contentType, bytes);
            if (jdbc.sql("update tenant set logo_url = ? where id = ?").params(MediaService.url(image), id).update() == 0) {
                throw notFound();
            }
        });
        return view(id);
    }

    /** Không tạo lại thì chỉ đẩy lại khóa đang có. Tạo lại mà một bên lỗi thì cả ba nơi về khóa cũ, để rạp vẫn thu được tiền. */
    @Transactional
    public MerchantView setMerchant(UUID id, boolean regenerateSecret) {
        lock(id);
        TenantSyncPayload old = payload(id);
        if (!regenerateSecret) {
            pushAll(old);
            return new MerchantView(old.merchantCode(), null);
        }
        String secret = Hashes.randomToken();
        jdbc.sql("update tenant_merchant set secret = ? where tenant_id = ?").params(secret, id).update();
        try {
            pushAll(payload(id));
        } catch (RuntimeException e) {
            log.warn("Tạo lại khóa của rạp {} không xong, đẩy lại khóa cũ: {}", id, e.toString());
            restore(old);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SYNC_FAILED", "Không đồng bộ được với dịch vụ khác");
        }
        return new MerchantView(old.merchantCode(), secret);
    }

    /** Hai bên cùng lúc: chạy lần lượt thì tổng thời gian chờ có thể vượt 20 giây của trang quản trị. */
    private void restore(TenantSyncPayload old) {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            pool.submit(() -> pushQuietly(old.id(), "payment-mock", () -> pushMerchant(old)));
            pool.submit(() -> pushQuietly(old.id(), "booking-service", () -> bookingSync.upsertTenant(old)));
        }
    }

    private static void pushQuietly(UUID id, String service, Runnable push) {
        try {
            push.run();
        } catch (RuntimeException e) {
            log.error("{} có thể đang giữ bản khác core-api của rạp {}, cần đồng bộ lại: {}", service, id, e.toString());
        }
    }

    /** Hỏi booking xong mới đọc DB, không @Transactional: booking treo thì không giữ kết nối nào chờ theo. */
    public List<TenantView> list() {
        return list(stats());
    }

    List<TenantView> list(PlatformStats stats) {
        Map<UUID, Long> counts = cinemaCounts.all();
        return jdbc.sql("select * from tenant order by created_at").query((rs, i) -> {
            UUID id = rs.getObject("id", UUID.class);
            return new TenantView(id, rs.getString("name"), rs.getString("slug"), rs.getString("status"),
                    rs.getString("logo_url"), rs.getString("brand_color"), rs.getInt("hold_minutes"),
                    rs.getInt("max_seats_per_hold"), counts.getOrDefault(id, 0L), stats == null ? null : stats.tenant(id).tickets(),
                    Sql.instant(rs, "created_at"));
        }).list();
    }

    public TenantView view(UUID id) {
        return view(id, stats());
    }

    TenantView view(UUID id, PlatformStats stats) {
        return list(stats).stream().filter(v -> v.id().equals(id)).findFirst()
                .orElseThrow(TenantService::notFound);
    }

    /** null khi booking-service không trả lời. */
    PlatformStats stats() {
        return orNull("booking-service", bookingSync::platformStats);
    }

    static <T> T orNull(String service, Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            log.warn("Không lấy được số liệu của {}: {}", service, e.toString());
            return null;
        }
    }

    /**
     * Ghi cấu hình rạp rồi đẩy sang booking-service, trong giao dịch của bên gọi. Đẩy lỗi thì đẩy lại bản cũ: có thể booking đã
     * nhận mà chỉ mất phản hồi, trong khi core sắp hoàn lại.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void change(UUID id, Runnable write) {
        lock(id);
        TenantSyncPayload old = payload(id);
        write.run();
        try {
            bookingSync.upsertTenant(payload(id));
        } catch (RuntimeException e) {
            pushQuietly(id, "booking-service", () -> bookingSync.upsertTenant(old));
            throw e;
        }
    }

    /**
     * Đường nào đẩy rạp sang dịch vụ khác cũng phải khóa ở đây rồi mới đọc và giữ tới khi đẩy xong, nếu không thì bản đọc
     * trước lúc khóa rạp hoặc đổi khóa bí mật có thể tới sau và đè lên bản mới.
     */
    private void lock(UUID id) {
        jdbc.sql("select id from tenant where id = ? for no key update").param(id).query(UUID.class).optional()
                .orElseThrow(TenantService::notFound);
    }

    private TenantSyncPayload payload(UUID id) {
        return jdbc.sql("""
                        select t.id, t.slug, t.name, t.status, t.hold_minutes, t.max_seats_per_hold, m.merchant_code, m.secret,
                               t.online_sales_enabled
                        from tenant t join tenant_merchant m on m.tenant_id = t.id where t.id = ?""")
                .param(id)
                .query((rs, i) -> new TenantSyncPayload(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        TenantStatus.valueOf(rs.getString("status")), rs.getInt("hold_minutes"), rs.getInt("max_seats_per_hold"),
                        rs.getString("merchant_code"), rs.getString("secret"), rs.getBoolean("online_sales_enabled")))
                .optional()
                .orElseThrow(TenantService::notFound);
    }

    private void pushAll(TenantSyncPayload p) {
        pushMerchant(p);
        bookingSync.upsertTenant(p);
    }

    private void pushMerchant(TenantSyncPayload p) {
        paymockSync.upsertMerchant(p.merchantCode(), p.name(), p.merchantSecret());
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy rạp");
    }
}
