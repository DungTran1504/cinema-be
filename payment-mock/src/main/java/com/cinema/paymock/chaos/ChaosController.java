package com.cinema.paymock.chaos;

import com.cinema.paymock.webhook.RecentPayments;
import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
class ChaosController {

    private final ChaosRepository chaos;
    private final RecentPayments payments;
    private final String host;
    private final String platformUrl;

    ChaosController(ChaosRepository chaos, RecentPayments payments, @Value("${paymock.public-base-url}") String publicBaseUrl,
                    @Value("${paymock.platform-base-url:}") String platformUrl) {
        this.chaos = chaos;
        this.payments = payments;
        this.host = URI.create(publicBaseUrl).getAuthority();
        this.platformUrl = platformUrl;
    }

    @GetMapping("/admin/api/chaos")
    @ResponseBody
    ChaosConfig get() {
        return chaos.get();
    }

    // Chỉ nhận JSON: trang khác không gửi hộ được bằng mật khẩu trình duyệt đang nhớ. Đừng thêm đường ghi bằng form.
    @PutMapping(value = "/admin/api/chaos", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    ChaosConfig put(@RequestBody ChaosConfig c) {
        return chaos.save(c);
    }

    @PatchMapping(value = "/admin/api/chaos", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    ChaosConfig patch(@RequestBody ChaosConfig.Patch p) {
        return chaos.patch(p);
    }

    @GetMapping("/admin/api/payments")
    @ResponseBody
    List<RecentPayments.RecentPayment> payments() {
        return payments.latest();
    }

    /** Trang chỉ có khung; cấu hình và giao dịch do chaos.js hỏi hai API trên. */
    @GetMapping("/admin/chaos")
    String page(Model model) {
        model.addAttribute("host", host);
        model.addAttribute("platformUrl", platformUrl);
        return "chaos";
    }
}
