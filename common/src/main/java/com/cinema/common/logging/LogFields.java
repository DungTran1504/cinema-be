package com.cinema.common.logging;

import org.slf4j.MDC;

/** Trường MDC chung của log JSON (spec §14): tenant, showtimeId, holdId, orderId. */
public final class LogFields {

    public static final String TENANT = "tenant";
    public static final String SHOWTIME = "showtimeId";
    public static final String HOLD = "holdId";
    public static final String ORDER = "orderId";

    private LogFields() {
    }

    public static void put(String key, Object value) {
        if (value != null) {
            MDC.put(key, value.toString());
        }
    }

    public static void clear() {
        MDC.remove(TENANT);
        MDC.remove(SHOWTIME);
        MDC.remove(HOLD);
        MDC.remove(ORDER);
    }
}
