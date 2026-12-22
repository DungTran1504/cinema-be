package com.cinema.booking.checkin;

import com.cinema.booking.ticket.TicketQr;
import com.cinema.common.db.Sql;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckinService {

    /** Mã đơn luôn 8 ký tự nên số thứ tự gõ thiếu gạch vẫn hiểu được. */
    private static final Pattern CODE = Pattern.compile("^([A-Z0-9]{8})(?:[-–—]?(\\d{1,3}))?$");

    private record TicketRow(UUID id, UUID orderId, UUID showtimeId, String label, String status, Instant usedAt, int guests) {
    }

    private record Show(UUID cinemaId, String cinemaName, String movieTitle, String roomName, Instant startsAt, String orderCode) {
    }

    private final JdbcClient jdbc;
    private final TicketQr qr;
    private final Clock clock;

    public CheckinService(JdbcClient jdbc, TicketQr qr, Clock clock) {
        this.jdbc = jdbc;
        this.qr = qr;
        this.clock = clock;
    }

    /** Có qr thì dùng qr, không thì mã nhập tay. {@code allowed} null = mọi suất. */
    @Transactional
    public CheckinResult check(String qrText, String code, Set<UUID> allowed, CinemaPrincipal staff) {
        List<TicketRow> tickets;
        if (qrText != null && !qrText.isBlank()) {
            var parsed = qr.parse(qrText);
            if (parsed.isEmpty()) {
                return CheckinResult.of("INVALID");
            }
            if (!parsed.get().tenantId().equals(TenantContext.require())) {
                return CheckinResult.of("WRONG_TENANT");
            }
            tickets = tickets(parsed.get().kind() == 'O' ? "t.order_id = ?" : "t.id = ?", parsed.get().id());
        } else {
            tickets = byCode(code);
        }
        if (tickets.isEmpty()) {
            return CheckinResult.of("INVALID");
        }
        UUID showtimeId = tickets.get(0).showtimeId();
        Show show = jdbc.sql("""
                        select s.cinema_id, s.cinema_name, s.movie_title, s.room_name, s.starts_at, o.code
                        from showtime_state s join orders o on o.showtime_id = s.showtime_id where o.id = ?""")
                .param(tickets.get(0).orderId())
                .query((rs, i) -> new Show(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                        Sql.instant(rs, "starts_at"), rs.getString(6)))
                .single();
        if ((allowed != null && !allowed.contains(showtimeId)) || !staff.canAccessCinema(show.cinemaId())) {
            return result("WRONG_SHOWTIME", tickets, show, null);
        }
        List<UUID> valid = tickets.stream().filter(t -> t.status().equals("VALID")).map(TicketRow::id).toList();
        if (valid.isEmpty()) {
            Instant usedAt = tickets.stream().map(TicketRow::usedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
            return result(usedAt != null ? "ALREADY_USED" : "VOID", tickets, show, usedAt);
        }
        Instant now = clock.instant();
        List<UUID> admitted = jdbc.sql("update ticket set status = 'USED', used_at = ? where id = any(?) and status = 'VALID' returning id")
                .params(Sql.ts(now), valid.toArray(UUID[]::new)).query(UUID.class).list();
        if (admitted.isEmpty()) {
            return result("ALREADY_USED", tickets, show, now);
        }
        return result("VALID", tickets.stream().filter(t -> admitted.contains(t.id())).toList(), show, null);
    }

    @Transactional(readOnly = true)
    public CheckinStats stats(List<UUID> showtimeIds, CinemaPrincipal staff) {
        TenantContext.require();
        UUID[] ids = showtimeIds.stream().distinct().toArray(UUID[]::new);
        List<UUID> cinemas = jdbc.sql("select cinema_id from showtime_state where showtime_id = any(?)").param(ids).query(UUID.class).list();
        if (cinemas.size() != ids.length) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất chiếu");
        }
        if (!cinemas.stream().allMatch(staff::canAccessCinema)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền với cụm rạp này");
        }
        return jdbc.sql("""
                        select count(*) filter (where t.status = 'USED') as used,
                               count(*) as sold,
                               coalesce(sum(case when si.seat_type = 'COUPLE' then 2 else 1 end) filter (where t.status = 'USED'), 0) as guests_in,
                               coalesce(sum(case when si.seat_type = 'COUPLE' then 2 else 1 end), 0) as guests
                        from ticket t left join seat_inventory si on si.showtime_id = t.showtime_id and si.seat_id = t.seat_id
                        where t.showtime_id = any(?) and t.status <> 'VOID'""")
                .param(ids)
                .query((rs, i) -> new CheckinStats(rs.getLong("used"), rs.getLong("sold"), rs.getLong("guests_in"), rs.getLong("guests")))
                .single();
    }

    /** Mã đơn ⇒ cả đơn; mã vé ⇒ vé thứ n theo cùng thứ tự với OrderViews. */
    private List<TicketRow> byCode(String code) {
        var m = CODE.matcher(code == null ? "" : code.replaceAll("(?U)\\s", "").toUpperCase(Locale.ROOT));
        if (!m.matches()) {
            return List.of();
        }
        List<TicketRow> all = jdbc.sql("select id from orders where code = ?").param(m.group(1)).query(UUID.class).optional()
                .map(orderId -> tickets("t.order_id = ?", orderId)).orElse(List.of());
        if (m.group(2) == null) {
            return all;
        }
        int n = Integer.parseInt(m.group(2));
        return n >= 1 && n <= all.size() ? List.of(all.get(n - 1)) : List.of();
    }

    private List<TicketRow> tickets(String where, UUID id) {
        return jdbc.sql("""
                        select t.*, si.seat_type from ticket t
                        left join seat_inventory si on si.showtime_id = t.showtime_id and si.seat_id = t.seat_id
                        where\s""" + where + " order by t.seat_label")
                .param(id)
                .query((rs, i) -> new TicketRow(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
                        rs.getObject("showtime_id", UUID.class), rs.getString("seat_label"), rs.getString("status"),
                        Sql.instant(rs, "used_at"), "COUPLE".equals(rs.getString("seat_type")) ? 2 : 1))
                .list();
    }

    private static CheckinResult result(String result, List<TicketRow> tickets, Show show, Instant usedAt) {
        return new CheckinResult(result, tickets.stream().map(TicketRow::label).toList(), show.roomName(), show.startsAt(), usedAt,
                show.cinemaId(), show.cinemaName(), show.movieTitle(), show.orderCode(),
                tickets.stream().mapToInt(TicketRow::guests).sum());
    }
}
