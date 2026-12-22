package com.cinema.booking.order;

import com.cinema.booking.ticket.TicketQr;
import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Dựng OrderView từ DB. Gọi trong giao dịch có tenant. */
@Component
public class OrderViews {

    private record Head(UUID id, UUID tenantId, String code, String status, String channel, UUID cinemaId, long amount, String method,
                        Instant payExp, Instant created, Instant paid, String name, String phone, String email,
                        OrderView.ShowtimeInfo showtime, Instant updated) {
    }

    private record Pay(String id, String url, String status) {
    }

    private record TicketRow(UUID orderId, UUID id, String seatLabel, String status) {
    }

    private record SeatRow(UUID orderId, OrderView.OrderSeat seat) {
    }

    private record PayRow(UUID orderId, Pay pay) {
    }

    private final JdbcClient jdbc;
    private final TicketQr qr;

    public OrderViews(JdbcClient jdbc, TicketQr qr) {
        this.jdbc = jdbc;
        this.qr = qr;
    }

    public OrderView load(UUID orderId) {
        List<OrderView> found = loadAll(List.of(orderId));
        if (found.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy đơn");
        }
        return found.getFirst();
    }

    /** Nạp nhiều đơn bằng 4 truy vấn, giữ thứ tự {@code ids}; id không có thì bỏ. */
    public List<OrderView> loadAll(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        UUID[] arr = ids.toArray(UUID[]::new);
        Map<UUID, Head> heads = new HashMap<>();
        jdbc.sql("""
                        select o.*, s.movie_title, s.cinema_name, s.room_name, s.starts_at, s.format, s.language, s.age_rating, s.poster_url
                        from orders o join showtime_state s on s.showtime_id = o.showtime_id where o.id = any(?)""")
                .param(arr)
                .query((rs, i) -> new Head(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class), rs.getString("code"),
                        rs.getString("status"), rs.getString("channel"), rs.getObject("cinema_id", UUID.class), rs.getLong("amount"),
                        rs.getString("payment_method"), Sql.instant(rs, "payment_expires_at"), Sql.instant(rs, "created_at"),
                        Sql.instant(rs, "paid_at"), rs.getString("customer_name"), rs.getString("phone"), rs.getString("email"),
                        new OrderView.ShowtimeInfo(rs.getObject("showtime_id", UUID.class), rs.getString("movie_title"),
                                rs.getString("cinema_name"), rs.getString("room_name"), Sql.instant(rs, "starts_at"), rs.getString("format"),
                                rs.getString("language"), rs.getString("age_rating"), rs.getString("poster_url")),
                        Sql.instant(rs, "updated_at")))
                .list().forEach(h -> heads.put(h.id(), h));
        Map<UUID, List<OrderView.OrderSeat>> seats = new HashMap<>();
        jdbc.sql("""
                        select os.order_id, os.seat_id, os.seat_label, os.price, si.seat_type
                        from order_seat os join orders o on o.id = os.order_id
                        left join seat_inventory si on si.showtime_id = o.showtime_id and si.seat_id = os.seat_id
                        where os.order_id = any(?) order by os.seat_label""")
                .param(arr)
                .query((rs, i) -> new SeatRow(rs.getObject("order_id", UUID.class), new OrderView.OrderSeat(rs.getObject("seat_id", UUID.class),
                        rs.getString("seat_label"), rs.getLong("price"), rs.getString("seat_type"))))
                .list().forEach(r -> seats.computeIfAbsent(r.orderId(), k -> new ArrayList<>()).add(r.seat()));
        Map<UUID, List<TicketRow>> tickets = new HashMap<>();
        jdbc.sql("select order_id, id, seat_label, status from ticket where order_id = any(?) order by seat_label")
                .param(arr)
                .query((rs, i) -> new TicketRow(rs.getObject("order_id", UUID.class), rs.getObject("id", UUID.class), rs.getString("seat_label"),
                        rs.getString("status")))
                .list().forEach(t -> tickets.computeIfAbsent(t.orderId(), k -> new ArrayList<>()).add(t));
        Map<UUID, Pay> pays = new HashMap<>();
        jdbc.sql("""
                        select distinct on (order_id) order_id, provider_payment_id, pay_url, status
                        from payment where order_id = any(?) order by order_id, created_at desc""")
                .param(arr)
                .query((rs, i) -> new PayRow(rs.getObject("order_id", UUID.class), new Pay(rs.getString("provider_payment_id"), rs.getString("pay_url"), rs.getString("status"))))
                .list().forEach(r -> pays.put(r.orderId(), r.pay()));
        List<OrderView> out = new ArrayList<>();
        for (UUID id : ids) {
            Head h = heads.get(id);
            if (h != null) {
                out.add(view(h, seats.getOrDefault(id, List.of()), tickets.getOrDefault(id, List.of()), pays.getOrDefault(id, new Pay(null, null, null))));
            }
        }
        return out;
    }

    private OrderView view(Head h, List<OrderView.OrderSeat> seats, List<TicketRow> rows, Pay pay) {
        boolean paid = h.status().equals(OrderStatus.PAID.name());
        List<OrderView.TicketView> tickets = IntStream.range(0, rows.size()).mapToObj(i -> {
            TicketRow t = rows.get(i);
            return new OrderView.TicketView(t.id(), t.seatLabel(), t.status(), paid ? qr.forTicket(h.tenantId(), t.id()) : null,
                    h.code() + "-" + (i + 1));
        }).toList();
        return new OrderView(h.id(), h.code(), h.status(), h.channel(), h.cinemaId(), h.amount(), h.method(), pay.id(), pay.url(), h.payExp(),
                h.created(), h.paid(), h.name(), h.phone(), h.email(), h.showtime(), seats, tickets,
                paid ? qr.forOrder(h.tenantId(), h.id()) : null, pay.status(),
                h.status().equals(OrderStatus.REFUNDED.name()) ? h.updated() : null);
    }
}
