package com.cinema.paymock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.paymock.support.PaymockTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "paymock.simulate-enabled=false")
class SimulateDisabledTest extends PaymockTestBase {

    @Test
    void simulateDisabledReturns404() {
        assertThat(simulate(create().text("paymentId"), "success").status()).isEqualTo(404);
    }
}
