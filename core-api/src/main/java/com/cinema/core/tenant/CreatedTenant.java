package com.cinema.core.tenant;

import com.cinema.core.staff.IssuedStaff;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** Rạp vừa tạo kèm chủ rạp; mật khẩu tạm của chủ rạp chỉ trả về lần này. */
public record CreatedTenant(@JsonUnwrapped TenantView tenant, IssuedStaff owner) {
}
