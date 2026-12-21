package com.cinema.booking.order;

import com.cinema.common.text.PhoneNumbers;
import com.cinema.common.web.ApiException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

public record CustomerInfo(String customerName, String phone, String email) {

    /** Email không bắt buộc: rỗng coi như không có. */
    public CustomerInfo {
        if (email != null && email.isBlank()) {
            email = null;
        }
    }

    public void validate() {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (customerName == null || customerName.isBlank() || customerName.length() > 100) {
            fields.put("customerName", "bắt buộc, tối đa 100 ký tự");
        }
        String p = PhoneNumbers.normalize(phone);
        if (p == null || !p.matches("^0\\d{9}$")) {
            fields.put("phone", "số điện thoại Việt Nam 10 số");
        }
        if (email != null && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            fields.put("email", "không hợp lệ");
        }
        if (!fields.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thông tin người nhận vé chưa hợp lệ", Map.of("fields", fields));
        }
    }
}
