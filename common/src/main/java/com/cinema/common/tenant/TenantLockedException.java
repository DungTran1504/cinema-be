package com.cinema.common.tenant;

import com.cinema.common.web.ApiException;
import org.springframework.http.HttpStatus;

/** Nhân viên của rạp đang bị khóa bán vé hoặc sửa dữ liệu. 409, vì quầy hiểu 403 khi giữ ghế là mã của người khác. */
public class TenantLockedException extends ApiException {

    public TenantLockedException() {
        super(HttpStatus.CONFLICT, "TENANT_LOCKED", "Rạp đang bị khóa nên chưa làm được việc này. Bạn liên hệ chủ nền tảng nhé.");
    }
}
