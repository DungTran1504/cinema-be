package com.cinema.paymock.payment;

import com.cinema.common.web.ApiException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
class PayPageController {

    private static final Map<String, String> RESULTS = Map.of("SUCCESS", "Giao dịch đã thành công", "FAILED", "Giao dịch thất bại",
            "CANCELLED", "Giao dịch đã hủy", "REFUNDED", "Giao dịch đã hoàn tiền");

    private final PaymentService payments;
    private final String host;

    PayPageController(PaymentService payments, @Value("${paymock.public-base-url}") String publicBaseUrl) {
        this.payments = payments;
        this.host = URI.create(publicBaseUrl).getAuthority();
    }

    @GetMapping("/pay/{id}")
    String page(@PathVariable String id, Model model) {
        var p = payments.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy giao dịch"));
        model.addAttribute("p", p);
        model.addAttribute("amountText", NumberFormat.getIntegerInstance(Locale.of("vi", "VN")).format(p.amount()) + " ₫");
        model.addAttribute("expiresAtMillis", p.expiresAt().toEpochMilli());
        model.addAttribute("host", host);
        model.addAttribute("ref", p.orderCode() != null ? p.orderCode() : p.orderRef());
        model.addAttribute("resultText", RESULTS.getOrDefault(p.status(), p.status()));
        model.addAttribute("returnLocation", returnLocation(p));
        return "pay";
    }

    @PostMapping("/pay/{id}/{action}")
    ResponseEntity<Void> act(@PathVariable String id, @PathVariable String action) {
        var p = payments.complete(id, action);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header("Location", returnLocation(p)).build();
    }

    /** Địa chỉ quay về rạp kèm kết quả có chữ ký; dùng cho chuyển hướng và liên kết trên trang đã xong. */
    String returnLocation(PaymentService.Payment p) {
        String sep = p.returnUrl().contains("?") ? "&" : "?";
        return p.returnUrl() + sep + "paymentId=" + p.id() + "&status=" + p.status() + "&sig="
                + URLEncoder.encode(payments.returnSignature(p), StandardCharsets.UTF_8);
    }
}
