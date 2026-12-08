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
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckinService {

    private record TicketRow(UUID id, UUID showtimeId, String label, String status, Instant usedAt) {
    }

    private record Show(UUID cinemaId, String roomName, Instant startsAt) {
    }

    private final JdbcClient jdbc;
    private final TicketQr qr;
    private final Clock clock;

    public CheckinService(JdbcClient jdbc, TicketQr qr, Clock clock) {
        this.jdbc = jdbc;
        this.qr = qr;
        this.clock = clock;
    }

    @Transactional
    public CheckinResult check(String code, UUID showtimeFilter, CinemaPrincipal staff) {
        var parsed = qr.parse(code);
        if (parsed.isEmpty()) {
            return CheckinResult.of("INVALID");
        }
        if (!parsed.get().tenantId().equals(TenantContext.require())) {
            return CheckinResult.of("WRONG_TENANT");
        }
        String where = parsed.get().kind() == 'O' ? "order_id = ?" : "id = ?";
        List<TicketRow> tickets = jdbc.sql("select * from ticket where " + where + " order by seat_label").param(parsed.get().id())
                .query((rs, i) -> new TicketRow(rs.getObject("id", UUID.class), rs.getObject("showtime_id", UUID.class),
                        rs.getString("seat_label"), rs.getString("status"), Sql.instant(rs, "used_at")))
                .list();
        if (tickets.isEmpty()) {
            return CheckinResult.of("INVALID");
        }
        UUID showtimeId = tickets.get(0).showtimeId();
        Show show = jdbc.sql("select cinema_id, room_name, starts_at from showtime_state where showtime_id = ?").param(showtimeId)
                .query((rs, i) -> new Show(rs.getObject(1, UUID.class), rs.getString(2), Sql.instant(rs, "starts_at"))).single();
        List<String> labels = tickets.stream().map(TicketRow::label).toList();
        if ((showtimeFilter != null && !showtimeFilter.equals(showtimeId)) || !staff.canAccessCinema(show.cinemaId())) {
            return new CheckinResult("WRONG_SHOWTIME", labels, show.roomName(), show.startsAt(), null);
        }
        List<UUID> valid = tickets.stream().filter(t -> t.status().equals("VALID")).map(TicketRow::id).toList();
        if (valid.isEmpty()) {
            Instant usedAt = tickets.stream().map(TicketRow::usedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
            return new CheckinResult(usedAt != null ? "ALREADY_USED" : "VOID", labels, show.roomName(), show.startsAt(), usedAt);
        }
        Instant now = clock.instant();
        List<String> admitted = jdbc.sql("update ticket set status = 'USED', used_at = ? where id = any(?) and status = 'VALID' returning seat_label")
                .params(Sql.ts(now), valid.toArray(UUID[]::new)).query(String.class).list();
        if (admitted.isEmpty()) {
            return new CheckinResult("ALREADY_USED", labels, show.roomName(), show.startsAt(), now);
        }
        return new CheckinResult("VALID", admitted.stream().sorted().toList(), show.roomName(), show.startsAt(), null);
    }

    @Transactional(readOnly = true)
    public CheckinStats stats(UUID showtimeId, CinemaPrincipal staff) {
        TenantContext.require();
        UUID cinemaId = jdbc.sql("select cinema_id from showtime_state where showtime_id = ?").param(showtimeId).query(UUID.class)
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy suất chiếu"));
        if (!staff.canAccessCinema(cinemaId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền với cụm rạp này");
        }
        return jdbc.sql("""
                        select count(*) filter (where status = 'USED') as used, count(*) filter (where status <> 'VOID') as sold
                        from ticket where showtime_id = ?""")
                .param(showtimeId).query((rs, i) -> new CheckinStats(rs.getLong("used"), rs.getLong("sold"))).single();
    }
}
