package com.cinema.paymock;

import com.cinema.testsupport.CinemaContainers;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import com.cinema.paymock.support.PaymockTestConfig;

@SpringBootTest
@ActiveProfiles("test")
@Import({CinemaContainers.class, PaymockTestConfig.class})
class ContextLoadsTest {

    @Test
    void contextLoads() {
    }
}
