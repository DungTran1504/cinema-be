package com.cinema.paymock.merchant;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class InternalMerchantController {

    record MerchantRequest(String name, String secret) {
    }

    private final MerchantRepository merchants;

    InternalMerchantController(MerchantRepository merchants) {
        this.merchants = merchants;
    }

    @PutMapping("/internal/merchants/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void upsert(@PathVariable String code, @RequestBody MerchantRequest r) {
        merchants.upsert(code, r.name(), r.secret());
    }
}
