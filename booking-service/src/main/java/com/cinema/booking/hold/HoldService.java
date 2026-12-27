package com.cinema.booking.hold;

import com.cinema.booking.inventory.HeldBy;
import com.cinema.booking.inventory.SeatStatus;
import com.cinema.booking.seatmap.SeatChange;
import com.cinema.booking.seatmap.SeatEvents;
import com.cinema.booking.seatmap.ShowtimeLock;
import com.cinema.booking.tenant.TenantRef;
import com.cinema.booking.tenant.TenantRefRepository;
import com.cinema.common.db.Sql;
import com.cinema.common.logging.LogFields;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.tenant.TenantLockedException;
import com.cinema.common.tenant.TenantStatus;
import com.cinema.common.web.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HoldService {

    public static final int COUNTER_MAX_SEATS = 20;

    public record HoldRow(UUID id, UUID showtimeId, String ownerType, UUID ownerRef, String tokenHash, String status, Instant expiresAt) {
    }

    private final JdbcClient jdbc;
    private final TenantRefRepository tenants;
    private final ShowtimeLock lock;
    private final SeatEvents events;
    private final Clock clock;
    private final MeterRegistry metrics;

    public HoldService(JdbcClient jdbc, TenantRefRepository tenants, ShowtimeLock lock, SeatEvents events, Clock clock,
                       MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.tenants = tenants;
        this.lock = lock;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
    }

    /** {@code clientHoldId} (quầy) do máy khách sinh: gọi lại cùng mã thì trả đúng lượt giữ đã tạo. */
    @Transactional
    public HoldResult create(UUID showtimeId, List<UUID> seatIds, HoldOwner owner, UUID clientHoldId) {
        TenantRef tenant = tenants.get(TenantContext.require());
        List<UUID> seats = distinct(seatIds);
        Instant now = clock.instant();
        LogFields.put(LogFields.SHOWTIME, showtimeId);
        if (clientHoldId == null) {
            rejectTaken(showtimeId, seats, now);
            lockForSale(showtimeId, now, tenant, owner);
        } else {
            // Khóa trước rồi mới tìm: hai lần gửi cùng mã chạy song song thì lần sau thấy lượt giữ của lần đầu.
            ShowtimeLock.Locked locked = lock.lock(showtimeId).orElseThrow(HoldService::notFound);
            if (find(clientHoldId).isPresent()) {
                return replay(clientHoldId, showtimeId, owner, now);
            }
            requireOnSale(locked, now, tenant, owner);
        }
        int max = maxSeats(tenant, owner);
        if (seats.size() > max) {
            throw maxExceeded(max);
        }
        UUID holdId = clientHoldId == null ? UUID.randomUUID() : clientHoldId;
        LogFields.put(LogFields.HOLD, holdId);
        String token = owner instanceof HoldOwner.Online ? HoldTokens.newToken() : null;
        Instant expires = now.plus(Duration.ofMinutes(tenant.holdMinutes()));
        int inserted = jdbc.sql("""
                insert into hold (id, tenant_id, showtime_id, owner_type, owner_ref, token_hash, status, expires_at, created_at)
                values (?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?) on conflict (id) do nothing""")
                .params(holdId, tenant.id(), showtimeId, heldBy(owner).name(),
                        owner instanceof HoldOwner.Counter c ? c.userId() : null, token == null ? null : HoldTokens.hash(token),
                        Sql.ts(expires), Sql.ts(now))
                .update();
        if (inserted == 0) {
            // Mã của rạp khác (RLS che nên find() không thấy) hoặc suất khác vừa tạo cùng lúc.
            throw holdIdTaken();
        }
        take(showtimeId, holdId, seats, heldBy(owner), expires, now);
        events.changed(showtimeId, changes(seats, SeatStatus.HELD, heldBy(owner)));
        count("success");
        return new HoldResult(holdId, token, expires, seats, "ACTIVE", null);
    }

    private HoldResult replay(UUID holdId, UUID showtimeId, HoldOwner owner, Instant now) {
        if (!verified(holdId, owner).showtimeId().equals(showtimeId)) {
            throw holdIdTaken();
        }
        return result(lockActive(holdId, now), null);
    }

    @Transactional
    public HoldResult addSeats(UUID holdId, List<UUID> seatIds, HoldOwner owner) {
        TenantRef tenant = tenants.get(TenantContext.require());
        HoldRow h = verified(holdId, owner);
        Instant now = clock.instant();
        lockForSale(h.showtimeId(), now, tenant, owner);
        h = lockActive(holdId, now);
        List<UUID> current = seatsOf(holdId);
        List<UUID> added = distinct(seatIds).stream().filter(s -> !current.contains(s)).toList();
        int max = maxSeats(tenant, owner);
        if (current.size() + added.size() > max) {
            throw maxExceeded(max);
        }
        if (added.isEmpty()) {
            return result(h, null);
        }
        take(h.showtimeId(), holdId, added, HeldBy.valueOf(h.ownerType()), h.expiresAt(), now);
        events.changed(h.showtimeId(), changes(added, SeatStatus.HELD, HeldBy.valueOf(h.ownerType())));
        count("success");
        return result(h, null);
    }

    @Transactional
    public HoldResult removeSeat(UUID holdId, UUID seatId, HoldOwner owner) {
        TenantContext.require();
        HoldRow h = verified(holdId, owner);
        Instant now = clock.instant();
        lock.lock(h.showtimeId()).orElseThrow(HoldService::notFound);
        h = lockActive(holdId, now);
        List<UUID> freed = free(h.showtimeId(), "hold_id = ? and seat_id = ? and status = 'HELD'", holdId, seatId);
        events.changed(h.showtimeId(), changes(freed, SeatStatus.AVAILABLE, null));
        return result(h, null);
    }

    @Transactional
    public void release(UUID holdId, HoldOwner owner) {
        TenantContext.require();
        HoldRow h = verified(holdId, owner);
        lock.lock(h.showtimeId()).orElseThrow(HoldService::notFound);
        jdbc.sql("select id from hold where id = ? for update").param(holdId).query(UUID.class).single();
        List<UUID> freed = free(h.showtimeId(), "hold_id = ? and status = 'HELD'", holdId);
        jdbc.sql("update hold set status = 'RELEASED' where id = ? and status = 'ACTIVE'").param(holdId).update();
        if (!freed.isEmpty()) {
            events.changed(h.showtimeId(), changes(freed, SeatStatus.AVAILABLE, null));
        }
    }

    @Transactional(readOnly = true)
    public HoldResult get(UUID holdId, HoldOwner owner) {
        TenantContext.require();
        HoldRow h = verified(holdId, owner);
        String status = h.status().equals("ACTIVE") && !h.expiresAt().isAfter(clock.instant()) ? "EXPIRED" : h.status();
        UUID orderId = jdbc.sql("select id from orders where hold_id = ? order by created_at desc limit 1").param(holdId)
                .query(UUID.class).optional().orElse(null);
        return new HoldResult(h.id(), null, h.expiresAt(), seatsOf(holdId), status, orderId);
    }

    /** Nhả ghế HELD quá hạn và đánh dấu lượt giữ hết hạn của một suất (job nền). Trả số ghế được nhả. */
    @Transactional
    public int releaseExpired(UUID showtimeId) {
        Instant now = clock.instant();
        lock.lock(showtimeId).orElseThrow(HoldService::notFound);
        List<UUID> freed = free(showtimeId, "status = 'HELD' and hold_expires_at < ?", Sql.ts(now));
        jdbc.sql("update hold set status = 'EXPIRED' where showtime_id = ? and status = 'ACTIVE' and expires_at < ?")
                .params(showtimeId, Sql.ts(now)).update();
        events.changed(showtimeId, changes(freed, SeatStatus.AVAILABLE, null));
        metrics.counter("booking.holds.expired.seats").increment(freed.size());
        return freed.size();
    }

    /** Lượt giữ đã kiểm chủ (không khóa). */
    public HoldRow verified(UUID holdId, HoldOwner owner) {
        LogFields.put(LogFields.HOLD, holdId);
        HoldRow h = find(holdId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "HOLD_NOT_FOUND", "Không tìm thấy lượt giữ ghế"));
        LogFields.put(LogFields.SHOWTIME, h.showtimeId());
        boolean ok = switch (owner) {
            case HoldOwner.Online o -> h.tokenHash() != null && o.token() != null && h.tokenHash().equals(HoldTokens.hash(o.token()));
            case HoldOwner.Counter c -> "COUNTER".equals(h.ownerType()) && c.userId().equals(h.ownerRef());
        };
        if (!ok) {
            throw new ApiException(HttpStatus.FORBIDDEN, "HOLD_FORBIDDEN", "Lượt giữ ghế không thuộc về bạn");
        }
        return h;
    }

    public List<UUID> seatsOf(UUID holdId) {
        return jdbc.sql("select seat_id from seat_inventory where hold_id = ? and status in ('HELD', 'PENDING_PAYMENT') order by seat_label")
                .param(holdId).query(UUID.class).list();
    }

    private java.util.Optional<HoldRow> find(UUID holdId) {
        return jdbc.sql("select * from hold where id = ?").param(holdId)
                .query((rs, i) -> new HoldRow(rs.getObject("id", UUID.class), rs.getObject("showtime_id", UUID.class),
                        rs.getString("owner_type"), rs.getObject("owner_ref", UUID.class), rs.getString("token_hash"),
                        rs.getString("status"), Sql.instant(rs, "expires_at")))
                .optional();
    }

    private HoldRow lockActive(UUID holdId, Instant now) {
        jdbc.sql("select id from hold where id = ? for update").param(holdId).query(UUID.class).single();
        HoldRow h = find(holdId).orElseThrow();
        if (!h.status().equals("ACTIVE") || !h.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.GONE, "HOLD_EXPIRED", "Lượt giữ ghế đã hết hạn");
        }
        return h;
    }

    private void lockForSale(UUID showtimeId, Instant now, TenantRef tenant, HoldOwner owner) {
        requireOnSale(lock.lock(showtimeId).orElseThrow(HoldService::notFound), now, tenant, owner);
    }

    private void requireOnSale(ShowtimeLock.Locked locked, Instant now, TenantRef tenant, HoldOwner owner) {
        boolean tenantLocked = tenant.status() == TenantStatus.LOCKED;
        if (tenantLocked && owner instanceof HoldOwner.Counter) {
            throw new TenantLockedException();
        }
        if ((tenantLocked || !tenant.onlineSalesEnabled()) && owner instanceof HoldOwner.Online) {
            throw onlineSalesPaused();
        }
        if (!"ON_SALE".equals(locked.salesStatus()) || !now.isBefore(locked.salesCloseAt())
                || (!locked.onlineSales() && owner instanceof HoldOwner.Online)) {
            count("closed");
            throw new ApiException(HttpStatus.CONFLICT, "SALES_CLOSED", "Suất chiếu đã ngừng bán");
        }
    }

    public static ApiException onlineSalesPaused() {
        return new ApiException(HttpStatus.CONFLICT, "ONLINE_SALES_PAUSED", "Rạp đang tạm ngưng bán vé online");
    }

    private void take(UUID showtimeId, UUID holdId, List<UUID> seats, HeldBy heldBy, Instant expires, Instant now) {
        List<UUID> taken = jdbc.sql("""
                        update seat_inventory
                           set status = 'HELD', held_by = ?, hold_id = ?, hold_expires_at = ?, updated_at = ?
                         where showtime_id = ? and seat_id = any(?)
                           and (status = 'AVAILABLE' or (status = 'HELD' and hold_expires_at < ?))
                        returning seat_id""")
                .params(heldBy.name(), holdId, Sql.ts(expires), Sql.ts(now), showtimeId, seats.toArray(UUID[]::new), Sql.ts(now))
                .query(UUID.class).list();
        if (taken.size() != seats.size()) {
            throw seatUnavailable(seats.stream().filter(s -> !taken.contains(s)).toList());
        }
    }

    /** Đọc không khóa: ghế đã có người giữ ⇒ 409 ngay, khỏi xếp hàng chờ khóa suất (E1). Lọt qua thì take() kiểm lại dưới khóa. */
    private void rejectTaken(UUID showtimeId, List<UUID> seats, Instant now) {
        List<UUID> taken = jdbc.sql("""
                        select seat_id from seat_inventory
                         where showtime_id = ? and seat_id = any(?)
                           and not (status = 'AVAILABLE' or (status = 'HELD' and hold_expires_at < ?))""")
                .params(showtimeId, seats.toArray(UUID[]::new), Sql.ts(now))
                .query(UUID.class).list();
        if (!taken.isEmpty()) {
            throw seatUnavailable(seats.stream().filter(taken::contains).toList());
        }
    }

    private ApiException seatUnavailable(List<UUID> seats) {
        count("conflict");
        return new ApiException(HttpStatus.CONFLICT, "SEAT_UNAVAILABLE", "Ghế vừa có người khác chọn",
                Map.of("seatIds", seats.stream().map(UUID::toString).toList()));
    }

    private List<UUID> free(UUID showtimeId, String where, Object... params) {
        List<Object> all = new ArrayList<>();
        all.add(Sql.ts(clock.instant()));
        all.add(showtimeId);
        all.addAll(List.of(params));
        return jdbc.sql("""
                        update seat_inventory set status = 'AVAILABLE', held_by = null, hold_id = null, hold_expires_at = null, updated_at = ?
                        where showtime_id = ? and\s""" + where + " returning seat_id")
                .params(all).query(UUID.class).list();
    }

    private HoldResult result(HoldRow h, String token) {
        return new HoldResult(h.id(), token, h.expiresAt(), seatsOf(h.id()), h.status(), null);
    }

    private static List<UUID> distinct(List<UUID> seatIds) {
        if (seatIds == null || seatIds.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Chưa chọn ghế", Map.of("fields", Map.of("seatIds", "bắt buộc")));
        }
        return new ArrayList<>(new LinkedHashSet<>(seatIds));
    }

    private static List<SeatChange> changes(List<UUID> seats, SeatStatus status, HeldBy heldBy) {
        return seats.stream().map(s -> new SeatChange(s, status, heldBy)).toList();
    }

    private static HeldBy heldBy(HoldOwner owner) {
        return owner instanceof HoldOwner.Counter ? HeldBy.COUNTER : HeldBy.ONLINE;
    }

    private static int maxSeats(TenantRef tenant, HoldOwner owner) {
        return owner instanceof HoldOwner.Counter ? Math.max(COUNTER_MAX_SEATS, tenant.maxSeatsPerHold()) : tenant.maxSeatsPerHold();
    }

    private ApiException maxExceeded(int max) {
        count("max_exceeded");
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "MAX_SEATS_EXCEEDED",
                "Mỗi lượt chỉ giữ tối đa " + max + " ghế", Map.of("max", max));
    }

    private void count(String result) {
        metrics.counter("booking.holds", "result", result).increment();
    }

    private static ApiException holdIdTaken() {
        return new ApiException(HttpStatus.CONFLICT, "HOLD_ID_TAKEN", "Mã lượt giữ đã dùng cho suất khác");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất chiếu");
    }
}
