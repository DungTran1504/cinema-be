package com.cinema.core.tenant;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Không gửi {@code ownerPassword} thì hệ thống cấp mật khẩu tạm. */
public record CreateTenantRequest(
        @NotBlank(message = "bắt buộc") @Size(max = 80, message = "tối đa 80 ký tự") String name,
        String slug,
        @NotBlank(message = "bắt buộc") @Email(message = "không hợp lệ") String ownerEmail,
        @NotBlank(message = "bắt buộc") @Size(max = 80, message = "tối đa 80 ký tự") String ownerName,
        String ownerPassword,
        @Pattern(regexp = "^#[0-9A-Fa-f]{6}$") String brandColor,
        String logoUrl) {

    public CreateTenantRequest {
        name = name == null ? null : name.strip();
        ownerName = ownerName == null ? null : ownerName.strip();
    }
}
