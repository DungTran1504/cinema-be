package com.cinema.booking.order;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderView(UUID id, String code, String status, String channel, UUID cinemaId, long amount, String paymentMethod,
                        String paymentId, String payUrl, Instant paymentExpiresAt, Instant createdAt, Instant paidAt,
                        String customerName, String phone, String email, ShowtimeInfo showtime, List<OrderSeat> seats,
                        List<TicketView> tickets, String qr, String paymentStatus, Instant refundedAt) {

    public record ShowtimeInfo(UUID id, String movieTitle, String cinemaName, String roomName, Instant startsAt, String format,
                               String language, String ageRating, String posterUrl) {
    }

    public record OrderSeat(UUID seatId, String label, long price, String type) {
    }

    /** code: mã in trên vé, {@code <mã đơn>-<thứ tự theo nhãn ghế>}. */
    public record TicketView(UUID id, String seatLabel, String status, String qr, String code) {
    }
}
