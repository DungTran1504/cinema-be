package com.cinema.paymock.payment;

import com.cinema.common.web.ApiException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
class PayPageController {

    private final PaymentService payments;

    PayPageController(PaymentService payments) {
        this.payments = payments;
    }

    @GetMapping("/pay/{id}")
    String page(@PathVariable String id, Model model) {
        var p = payments.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy giao dịch"));
        model.addAttribute("p", p);
        model.addAttribute("amountText", NumberFormat.getIntegerInstance(Locale.of("vi", "VN")).format(p.amount()) + " ₫");
        model.addAttribute("expiresAtMillis", p.expiresAt().toEpochMilli());
        return "pay";
    }

    @PostMapping("/pay/{id}/{action}")
    ResponseEntity<Void> act(@PathVariable String id, @PathVariable String action) {
        var p = payments.complete(id, action);
        String sep = p.returnUrl().contains("?") ? "&" : "?";
        String location = p.returnUrl() + sep + "paymentId=" + p.id() + "&status=" + p.status() + "&sig="
                + URLEncoder.encode(payments.returnSignature(p), StandardCharsets.UTF_8);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", location).build();
    }
}
