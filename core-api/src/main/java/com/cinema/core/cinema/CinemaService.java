package com.cinema.core.cinema;

import com.cinema.common.domain.SeatType;
import com.cinema.common.security.CinemaPrincipal;
import com.cinema.common.security.Role;
import com.cinema.common.tenant.TenantContext;
import com.cinema.common.web.ApiException;
import com.cinema.core.security.Access;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CinemaService {

    public record CinemaRequest(String name, String address, String openingHours) {
    }

    public record RoomRequest(String name, RoomLayout layout) {
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public CinemaService(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    @Transactional(readOnly = true)
    public List<CinemaView> cinemas() {
        CinemaPrincipal p = Access.requireAny(Access.STAFF);
        return jdbc.sql("select * from cinema order by created_at").query((rs, i) -> new CinemaView(
                        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("address"), rs.getString("opening_hours")))
                .list().stream().filter(c -> p.canAccessCinema(c.id())).toList();
    }

    @Transactional
    public CinemaView createCinema(CinemaRequest r) {
        Access.requireAny(Role.TENANT_OWNER);
        requireName(r.name());
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into cinema (id, tenant_id, name, address, opening_hours) values (?, ?, ?, ?, ?)")
                .params(id, TenantContext.require(), r.name(), r.address(), r.openingHours()).update();
        return new CinemaView(id, r.name(), r.address(), r.openingHours());
    }

    @Transactional
    public CinemaView updateCinema(UUID id, CinemaRequest r) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        requireCinemaVisible(id);
        Access.requireCinema(p, id);
        requireName(r.name());
        jdbc.sql("update cinema set name = ?, address = ?, opening_hours = ? where id = ?")
                .params(r.name(), r.address(), r.openingHours(), id).update();
        return new CinemaView(id, r.name(), r.address(), r.openingHours());
    }

    @Transactional(readOnly = true)
    public CinemaView cinema(UUID id) {
        CinemaPrincipal p = Access.requireAny(Access.STAFF);
        CinemaView c = jdbc.sql("select * from cinema where id = ?").param(id).query((rs, i) -> new CinemaView(
                        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("address"), rs.getString("opening_hours")))
                .optional().orElseThrow(Access::notFound);
        Access.requireCinema(p, id);
        return c;
    }

    @Transactional(readOnly = true)
    public List<RoomView> rooms(UUID cinemaId) {
        CinemaPrincipal p = Access.requireAny(Access.STAFF);
        requireCinemaVisible(cinemaId);
        Access.requireCinema(p, cinemaId);
        return jdbc.sql("select id from room where cinema_id = ? order by created_at").param(cinemaId).query(UUID.class).list()
                .stream().map(this::load).toList();
    }

    @Transactional
    public RoomView createRoom(UUID cinemaId, RoomRequest r) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        requireCinemaVisible(cinemaId);
        Access.requireCinema(p, cinemaId);
        requireName(r.name());
        requireValid(r.layout());
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into room (id, tenant_id, cinema_id, name, rows, cols, row_labels) values (?, ?, ?, ?, ?, ?, ?)")
                .params(id, TenantContext.require(), cinemaId, r.name(), r.layout().rows(), r.layout().cols(),
                        r.layout().rowLabels().toArray(String[]::new))
                .update();
        insertSeats(id, r.layout());
        return load(id);
    }

    @Transactional(readOnly = true)
    public RoomView room(UUID id) {
        CinemaPrincipal p = Access.requireAny(Access.STAFF);
        RoomView v = load(id);
        Access.requireCinema(p, v.cinemaId());
        return v;
    }

    @Transactional
    public RoomView updateRoom(UUID id, RoomRequest r) {
        CinemaPrincipal p = Access.requireAny(Access.MANAGERS);
        RoomView current = load(id);
        Access.requireCinema(p, current.cinemaId());
        requireName(r.name());
        requireValid(r.layout());
        jdbc.sql("update room set name = ?, rows = ?, cols = ?, row_labels = ? where id = ?")
                .params(r.name(), r.layout().rows(), r.layout().cols(), r.layout().rowLabels().toArray(String[]::new), id)
                .update();
        jdbc.sql("delete from seat where room_id = ?").param(id).update();
        insertSeats(id, r.layout());
        return load(id);
    }

    /** Ghế của phòng, dùng khi mở bán suất chiếu. Gọi trong giao dịch có tenant. */
    public List<SeatRow> seatsOf(UUID roomId) {
        return jdbc.sql("select * from seat where room_id = ? order by row_idx, col_idx").param(roomId)
                .query((rs, i) -> new SeatRow(rs.getObject("id", UUID.class), rs.getString("label"),
                        SeatType.valueOf(rs.getString("seat_type")), rs.getBoolean("broken"), rs.getInt("row_idx"), rs.getInt("col_idx"),
                        rs.getInt("col_span")))
                .list();
    }

    public void requireCinemaVisible(UUID cinemaId) {
        if (jdbc.sql("select count(*) from cinema where id = ?").param(cinemaId).query(Long.class).single() == 0) {
            throw Access.notFound();
        }
    }

    private RoomView load(UUID id) {
        record Head(UUID cinemaId, String name, int rows, int cols, List<String> labels) {
        }
        Head h = jdbc.sql("select * from room where id = ?").param(id)
                .query((rs, i) -> new Head(rs.getObject("cinema_id", UUID.class), rs.getString("name"), rs.getInt("rows"),
                        rs.getInt("cols"), Arrays.asList((String[]) rs.getArray("row_labels").getArray())))
                .optional().orElseThrow(Access::notFound);
        List<LayoutSeat> seats = jdbc.sql("select * from seat where room_id = ? order by row_idx, col_idx").param(id)
                .query((rs, i) -> new LayoutSeat(rs.getInt("row_idx"), rs.getInt("col_idx"), rs.getInt("col_span"),
                        SeatType.valueOf(rs.getString("seat_type")), rs.getString("label"), rs.getBoolean("broken")))
                .list();
        Map<String, Long> counts = new LinkedHashMap<>();
        Map<SeatType, Long> byType = new EnumMap<>(SeatType.class);
        for (SeatType t : SeatType.values()) {
            byType.put(t, 0L);
        }
        seats.forEach(s -> byType.merge(s.type(), 1L, Long::sum));
        byType.forEach((t, n) -> counts.put(t.name(), n));
        return new RoomView(id, h.cinemaId(), h.name(), new RoomLayout(h.rows(), h.cols(), h.labels(), seats), counts);
    }

    private void insertSeats(UUID roomId, RoomLayout layout) {
        UUID tenant = TenantContext.require();
        List<Object[]> rows = new ArrayList<>();
        for (LayoutSeat s : layout.seats()) {
            rows.add(new Object[] {UUID.randomUUID(), tenant, roomId, s.row(), s.col(), s.span(), s.type().name(), s.label(), s.broken()});
        }
        template.batchUpdate("""
                insert into seat (id, tenant_id, room_id, row_idx, col_idx, col_span, seat_type, label, broken)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)""", rows);
    }

    private static void requireValid(RoomLayout layout) {
        List<String> errors = RoomLayoutValidator.validate(layout);
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LAYOUT_INVALID", "Sơ đồ phòng chưa hợp lệ", Map.of("errors", errors));
        }
    }

    private static void requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thiếu tên", Map.of("fields", Map.of("name", "bắt buộc")));
        }
    }
}
