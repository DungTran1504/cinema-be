package com.cinema.booking.ticket;

import com.cinema.common.crypto.Hmac;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Mã QR vé: O.<tenantId>.<orderId>.<sig> (cả đơn) hoặc T.<tenantId>.<ticketId>.<sig> (một vé). */
@Component
public class TicketQr {

    public record ParsedQr(char kind, UUID tenantId, UUID id) {
    }

    private final String secret;

    public TicketQr(@Value("${cinema.ticket.qr-secret}") String secret) {
        this.secret = secret;
    }

    public String forOrder(UUID tenantId, UUID orderId) {
        return build('O', tenantId, orderId);
    }

    public String forTicket(UUID tenantId, UUID ticketId) {
        return build('T', tenantId, ticketId);
    }

    public Optional<ParsedQr> parse(String qr) {
        if (qr == null) {
            return Optional.empty();
        }
        String[] parts = qr.trim().split("\\.");
        if (parts.length != 4 || !(parts[0].equals("O") || parts[0].equals("T"))) {
            return Optional.empty();
        }
        String payload = parts[0] + "." + parts[1] + "." + parts[2];
        if (!Hmac.verify(secret, payload, parts[3])) {
            return Optional.empty();
        }
        try {
            return Optional.of(new ParsedQr(parts[0].charAt(0), UUID.fromString(parts[1]), UUID.fromString(parts[2])));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private String build(char kind, UUID tenantId, UUID id) {
        String payload = kind + "." + tenantId + "." + id;
        return payload + "." + Hmac.sign(secret, payload);
    }
}
