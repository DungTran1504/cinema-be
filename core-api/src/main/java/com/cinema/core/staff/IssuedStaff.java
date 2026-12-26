package com.cinema.core.staff;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** Tài khoản kèm mật khẩu tạm, chỉ trả về lúc tạo hoặc cấp lại; {@code tempPassword} trống khi bên gọi tự đặt mật khẩu. */
public record IssuedStaff(@JsonUnwrapped StaffView staff, String tempPassword) {

    /** Che mật khẩu: Spring ghi thân trả về ra log khi bật mức DEBUG. */
    @Override
    public String toString() {
        return "IssuedStaff[staff=" + staff + ", tempPassword=***]";
    }
}
