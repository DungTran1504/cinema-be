package com.cinema.core.tenant;

import com.cinema.core.staff.StaffView;
import com.cinema.core.sync.PaymockStats;
import java.util.List;

/** Một rạp cho chủ nền tảng. {@code seats} không gồm ghế hỏng, {@code accounts} là tài khoản đang mở. Không bao giờ có khóa bí mật. */
public record TenantDetail(TenantView tenant, List<StaffView> owners, List<String> cinemas, long rooms, long seats, long accounts,
                           Long revenueThisMonth, String merchantCode, PaymockStats.Webhooks webhooks) {
}
