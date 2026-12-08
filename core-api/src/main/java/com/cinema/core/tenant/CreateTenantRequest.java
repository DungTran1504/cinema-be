package com.cinema.core.tenant;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateTenantRequest(
        @NotBlank String name,
        String slug,
        @NotBlank @Email String ownerEmail,
        @NotBlank String ownerName,
        @NotBlank @Size(min = 8) String ownerPassword,
        @Pattern(regexp = "^#[0-9A-Fa-f]{6}$") String brandColor,
        String logoUrl) {
}
