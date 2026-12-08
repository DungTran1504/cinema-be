package com.cinema.booking.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cinema.booking")
public record BookingProperties(String publicBaseUrl, List<String> allowedReturnUrlPrefixes) {

    public BookingProperties {
        allowedReturnUrlPrefixes = allowedReturnUrlPrefixes == null ? List.of() : List.copyOf(allowedReturnUrlPrefixes);
    }
}
