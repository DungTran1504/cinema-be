package com.cinema.booking.payment;

import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class WebhookController {

    private final WebhookService webhooks;

    WebhookController(WebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping("/api/v1/booking/payments/webhook")
    Map<String, String> receive(@RequestBody String body, @RequestHeader(value = "X-Signature", required = false) String signature) {
        return Map.of("result", webhooks.handle(body, signature));
    }
}
