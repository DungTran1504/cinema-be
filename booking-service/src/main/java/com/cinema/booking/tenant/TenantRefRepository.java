package com.cinema.booking.tenant;

import com.cinema.common.tenant.TenantStatus;
import com.cinema.common.web.ApiException;
import com.cinema.common.web.SentAt;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Bảng tenant_ref không bật RLS: tra theo slug/merchant trước khi biết rạp. */
@Repository
public class TenantRefRepository {

    private final JdbcClient jdbc;
    private final Clock clock;

    public TenantRefRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** core-api giữ tên miền con duy nhất, nên dòng khác id mang cùng tên là của lần tạo rạp đã bị bỏ: nhả tên cho rạp này. */
    @Transactional
    public void upsert(TenantSyncPayload p, Instant sentAt) {
        SentAt.requireFresh(sentAt, clock);
        // id dài hơn 32 ký tự nên không trùng tên miền con nào.
        jdbc.sql("update tenant_ref set slug = id::text where slug = ? and id <> ?").params(p.slug(), p.id()).update();
        jdbc.sql("""
                insert into tenant_ref (id, slug, name, status, hold_minutes, max_seats_per_hold, merchant_code, merchant_secret,
                    online_sales_enabled)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set slug = excluded.slug, name = excluded.name, status = excluded.status,
                    hold_minutes = excluded.hold_minutes, max_seats_per_hold = excluded.max_seats_per_hold,
                    merchant_code = excluded.merchant_code, merchant_secret = excluded.merchant_secret,
                    online_sales_enabled = excluded.online_sales_enabled""")
                .params(p.id(), p.slug(), p.name(), p.status().name(), p.holdMinutes(), p.maxSeatsPerHold(), p.merchantCode(),
                        p.merchantSecret(), !Boolean.FALSE.equals(p.onlineSalesEnabled()))
                .update();
    }

    public TenantRef get(UUID id) {
        return find("id = ?", id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TENANT_NOT_FOUND", "Không tìm thấy rạp"));
    }

    public Optional<TenantRef> bySlug(String slug) {
        return find("slug = ?", slug);
    }

    public Optional<TenantRef> byMerchantCode(String code) {
        return find("merchant_code = ?", code);
    }

    private Optional<TenantRef> find(String where, Object param) {
        return jdbc.sql("select * from tenant_ref where " + where).param(param).query(TenantRefRepository::map).optional();
    }

    private static TenantRef map(ResultSet rs, int i) throws SQLException {
        return new TenantRef(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                TenantStatus.valueOf(rs.getString("status")), rs.getInt("hold_minutes"), rs.getInt("max_seats_per_hold"),
                rs.getString("merchant_code"), rs.getString("merchant_secret"), rs.getBoolean("online_sales_enabled"));
    }
}
