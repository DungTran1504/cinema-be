package com.cinema.booking;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cinema.booking.jobs.PaymentReconcileJob;
import com.cinema.booking.order.OrderService;
import com.cinema.booking.payment.WebhookService;
import com.cinema.booking.support.BookingTestBase;
import com.cinema.testsupport.OwnerSql;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/** Log JSON phải mang tenant, showtimeId, holdId, orderId khi có (spec §14). */
class LogContextTest extends BookingTestBase {

    @Autowired
    PaymentReconcileJob reconcileJob;

    final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private Map<String, String> mdcOfLastWarn(Class<?> source) {
        return appender.list.stream().filter(e -> e.getLoggerName().equals(source.getName())).reduce((a, b) -> b)
                .orElseThrow().getMDCPropertyMap();
    }

    private void capture(Class<?>... sources) {
        appender.start();
        for (Class<?> c : sources) {
            ((Logger) LoggerFactory.getLogger(c)).addAppender(appender);
        }
    }

    @AfterEach
    void detach() {
        ((Logger) LoggerFactory.getLogger(OrderService.class)).detachAppender(appender);
        ((Logger) LoggerFactory.getLogger(WebhookService.class)).detachAppender(appender);
    }

    @Test
    void paymentCreationFailureLogCarriesIds() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var h = holdOnline(t, st, st.seat(1));
        capture(OrderService.class);
        gateway.failNext();
        assertThat(createOrder(t, h).status()).isEqualTo(502);
        var mdc = mdcOfLastWarn(OrderService.class);
        assertThat(mdc).containsEntry("tenant", t.id().toString())
                .containsEntry("showtimeId", st.showtimeId().toString())
                .containsEntry("holdId", h.text("holdId"))
                .containsKey("orderId");
    }

    @Test
    void jobRefundFailureLogCarriesTenantAndOrder() {
        var t = tenant();
        var st = openShowtime(t, 5);
        var h = holdOnline(t, st, st.seat(1));
        var o = createOrder(t, h);
        OwnerSql.update("update orders set status = 'PAID_NO_SEAT' where id = ?", UUID.fromString(o.text("id")));
        capture(WebhookService.class);
        gateway.failRefundOnce(o.text("paymentId"));
        reconcileJob.run();
        var mdc = mdcOfLastWarn(WebhookService.class);
        assertThat(mdc).containsEntry("tenant", t.id().toString()).containsEntry("orderId", o.text("id"));
    }
}
