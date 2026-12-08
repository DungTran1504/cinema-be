package com.cinema.core.price;

import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/admin/cinemas/{cinemaId}/prices")
class PriceController {

    private final PriceService prices;

    PriceController(PriceService prices) {
        this.prices = prices;
    }

    @GetMapping
    Map<String, Long> get(@PathVariable UUID cinemaId) {
        return prices.get(cinemaId);
    }

    @PutMapping
    Map<String, Long> put(@PathVariable UUID cinemaId, @RequestBody Map<String, Long> body) {
        return prices.put(cinemaId, body);
    }
}
