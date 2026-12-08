package com.cinema.core.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
public class CoreTestConfig {

    @Bean
    @Primary
    RecordingBookingSync recordingBookingSync() {
        return new RecordingBookingSync();
    }

    @Bean
    @Primary
    RecordingPaymockSync recordingPaymockSync() {
        return new RecordingPaymockSync();
    }
}
