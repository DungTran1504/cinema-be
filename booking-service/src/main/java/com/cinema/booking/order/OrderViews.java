package com.cinema.booking.order;

import com.cinema.booking.ticket.TicketQr;
import com.cinema.common.db.Sql;
import com.cinema.common.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Dựng OrderView từ DB. Gọi trong giao dịch có tenant. */
@Component
public class OrderViews {

    private final JdbcClient jdbc;
    private final TicketQr qr;

    public OrderViews(JdbcClient jdbc, TicketQr qr) {
        this.jdbc = jdbc;
        this.qr = qr;
    }

    public OrderView load(UUID orderId) {
        record Head(UUID tenantId, String code, String status, String channel, UUID cinemaId, long amount, String method,
                    java.time.Instant payExp, java.time.Instant created, java.time.Instant paid, String name, String phone, String email,
                    OrderView.ShowtimeInfo showtime) {
        }
        Head h = jdbc.sql("""
                        select o.*, s.movie_title, s.cinema_name, s.room_name, s.starts_at
                        from orders o join showtime_state s on s.showtime_id = o.showtime_id where o.id = ?""")
                .param(orderId)
                .query((rs, i) -> new Head(rs.getObject("tenant_id", UUID.class), rs.getString("code"), rs.getString("status"),
                        rs.getString("channel"), rs.getObject("cinema_id", UUID.class), rs.getLong("amount"), rs.getString("payment_method"),
                        Sql.instant(rs, "payment_expires_at"), Sql.instant(rs, "created_at"), Sql.instant(rs, "paid_at"),
                        rs.getString("customer_name"), rs.getString("phone"), rs.getString("email"),
                        new OrderView.ShowtimeInfo(rs.getObject("showtime_id", UUID.class), rs.getString("movie_title"),
                                rs.getString("cinema_name"), rs.getString("room_name"), Sql.instant(rs, "starts_at"))))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy đơn"));
        boolean paid = h.status().equals(OrderStatus.PAID.name());
        List<OrderView.OrderSeat> seats = jdbc.sql("select seat_id, seat_label, price from order_seat where order_id = ? order by seat_label")
                .param(orderId)
                .query((rs, i) -> new OrderView.OrderSeat(rs.getObject("seat_id", UUID.class), rs.getString("seat_label"), rs.getLong("price")))
                .list();
        List<OrderView.TicketView> tickets = jdbc.sql("select id, seat_label, status from ticket where order_id = ? order by seat_label")
                .param(orderId)
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new OrderView.TicketView(id, rs.getString("seat_label"), rs.getString("status"),
                            paid ? qr.forTicket(h.tenantId(), id) : null);
                })
                .list();
        record Pay(String id, String url) {
        }
        Pay pay = jdbc.sql("select provider_payment_id, pay_url from payment where order_id = ? order by created_at desc limit 1")
                .param(orderId).query((rs, i) -> new Pay(rs.getString(1), rs.getString(2))).optional().orElse(new Pay(null, null));
        return new OrderView(orderId, h.code(), h.status(), h.channel(), h.cinemaId(), h.amount(), h.method(), pay.id(), pay.url(),
                h.payExp(), h.created(), h.paid(), h.name(), h.phone(), h.email(), h.showtime(), seats, tickets,
                paid ? qr.forOrder(h.tenantId(), orderId) : null);
    }
}
