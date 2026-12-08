package com.cinema.realtime.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
public class RealtimeTestConfig {

    @Bean
    @Primary
    FakeSnapshotClient fakeSnapshotClient() {
        return new FakeSnapshotClient();
    }
}
