package com.cinema.core.tenant;

/** {@code secret} chỉ có ngay sau khi tạo lại khóa. */
public record MerchantView(String merchantCode, String secret) {

    /** Che khóa: Spring ghi thân trả về ra log khi bật mức DEBUG. */
    @Override
    public String toString() {
        return "MerchantView[merchantCode=" + merchantCode + ", secret=***]";
    }
}
