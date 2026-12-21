package com.cinema.paymock.payment;

import com.cinema.common.web.ApiException;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
class PaymentApiController {

    private final PaymentService payments;
    private final boolean simulateEnabled;

    PaymentApiController(PaymentService payments, @Value("${paymock.simulate-enabled:false}") boolean simulateEnabled) {
        this.payments = payments;
        this.simulateEnabled = simulateEnabled;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> create(@RequestBody String body, @RequestHeader(value = "X-Signature", required = false) String signature) {
        return payments.create(body, signature);
    }

    @GetMapping("/{id}")
    Map<String, Object> get(@PathVariable String id, @RequestHeader(value = "X-Merchant-Code", required = false) String merchant,
                            @RequestHeader(value = "X-Signature", required = false) String signature) {
        var p = payments.getSigned(id, merchant, signature);
        return Map.of("paymentId", p.id(), "status", p.status(), "amount", p.amount(), "orderRef", p.orderRef());
    }

    @PostMapping("/{id}/refund")
    Map<String, String> refund(@PathVariable String id, @RequestHeader(value = "X-Merchant-Code", required = false) String merchant,
                               @RequestHeader(value = "X-Signature", required = false) String signature) {
        return Map.of("status", payments.refund(id, merchant, signature));
    }

    @PostMapping("/{id}/cancel")
    Map<String, String> cancel(@PathVariable String id, @RequestHeader(value = "X-Merchant-Code", required = false) String merchant,
                               @RequestHeader(value = "X-Signature", required = false) String signature) {
        return Map.of("status", payments.cancelSigned(id, merchant, signature));
    }

    @PostMapping("/{id}/simulate")
    Map<String, String> simulate(@PathVariable String id, @RequestParam String result) {
        if (!simulateEnabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không bật chế độ giả lập");
        }
        return Map.of("status", payments.complete(id, result).status());
    }
}
