package com.cinema.core.tenant;

import com.cinema.core.sync.PlatformStats;
import java.time.Instant;
import java.util.List;

/**
 * Dịch vụ nào không trả lời thì phần của nó là null và cờ ở {@code services} là false. {@code stuck}, {@code chaos} còn null
 * khi booking chưa đo lần nào và khi nút vặn sự cố tắt hẳn.
 */
public record PlatformOverview(List<TenantView> tenants, Long previousTickets, PlatformStats.Payments payments, Services services,
                               PlatformStats.Stuck stuck, Chaos chaos, Instant asOf) {

    public record Services(boolean booking, boolean payments) {
    }

    public record Chaos(String url, boolean on) {
    }
}
