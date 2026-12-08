package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.booking.ticket.TicketQr;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TicketQrTest {

    final TicketQr qr = new TicketQr("k");
    final UUID tenant = UUID.randomUUID();
    final UUID order = UUID.randomUUID();

    @Test
    void roundTrip() {
        var parsed = qr.parse(qr.forOrder(tenant, order)).orElseThrow();
        assertThat(parsed.kind()).isEqualTo('O');
        assertThat(parsed.tenantId()).isEqualTo(tenant);
        assertThat(parsed.id()).isEqualTo(order);
    }

    @Test
    void tamperedQrRejected() {
        var q = qr.forOrder(tenant, order);
        assertThat(qr.parse(q.replace(order.toString(), UUID.randomUUID().toString()))).isEmpty();
    }

    @Test
    void otherSecretRejected() {
        assertThat(new TicketQr("khac").parse(qr.forTicket(tenant, order))).isEmpty();
    }

    @Test
    void garbageRejected() {
        assertThat(qr.parse("xin-chao")).isEmpty();
        assertThat(qr.parse(null)).isEmpty();
    }
}
