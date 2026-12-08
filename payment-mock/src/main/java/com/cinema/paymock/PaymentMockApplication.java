package com.cinema.paymock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.cinema")
public class PaymentMockApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentMockApplication.class, args);
    }
}
