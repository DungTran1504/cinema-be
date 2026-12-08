package com.cinema.paymock.chaos;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
class ChaosController {

    private final ChaosRepository chaos;
    private final JdbcClient jdbc;

    ChaosController(ChaosRepository chaos, JdbcClient jdbc) {
        this.chaos = chaos;
        this.jdbc = jdbc;
    }

    @GetMapping("/admin/api/chaos")
    @ResponseBody
    ChaosConfig get() {
        return chaos.get();
    }

    @PutMapping("/admin/api/chaos")
    @ResponseBody
    ChaosConfig put(@RequestBody ChaosConfig c) {
        return chaos.save(c);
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

    @PostMapping("/admin/chaos")
    String save(@ModelAttribute ChaosConfig c) {
        chaos.save(c);
        return "redirect:/admin/chaos";
    }
}
