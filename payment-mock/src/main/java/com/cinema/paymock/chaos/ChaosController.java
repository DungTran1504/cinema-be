package com.cinema.paymock.chaos;

import com.cinema.paymock.webhook.RecentPayments;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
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
    private final JdbcClient jdbc;
    private final RecentPayments payments;

    ChaosController(ChaosRepository chaos, JdbcClient jdbc, RecentPayments payments) {
        this.chaos = chaos;
        this.jdbc = jdbc;
        this.payments = payments;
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

    @GetMapping("/admin/chaos")
    String page(Model model) {
        model.addAttribute("chaos", chaos.get());
        List<Map<String, Object>> recent = jdbc.sql("""
                select d.payment_id, d.event_id, d.status, d.attempt, d.next_attempt_at, d.last_error, p.status as payment_status
                from webhook_delivery d join payment p on p.id = d.payment_id order by d.created_at desc limit 30""").query().listOfRows();
        model.addAttribute("deliveries", recent);
        return "chaos";
    }
}
