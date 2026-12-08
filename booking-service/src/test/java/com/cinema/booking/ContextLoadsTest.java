package com.cinema.booking;

import com.cinema.testsupport.CinemaContainers;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import com.cinema.booking.support.BookingTestConfig;

@SpringBootTest
@ActiveProfiles("test")
@Import({CinemaContainers.class, BookingTestConfig.class})
class ContextLoadsTest {

    @Test
    void contextLoads() {
    }
}
