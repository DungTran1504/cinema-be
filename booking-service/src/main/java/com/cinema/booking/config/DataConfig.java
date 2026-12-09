package com.cinema.booking.config;

import com.cinema.common.tenant.TenantAwareTransactionManager;
import com.cinema.common.time.Clocks;
import com.cinema.common.web.IpRanges;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class DataConfig {

    @Bean
    @Primary
    TenantAwareTransactionManager transactionManager(DataSource dataSource) {
        return new TenantAwareTransactionManager(dataSource);
    }

    /** Proxy được tin header IP; mặc định các dải nội bộ (Traefik, cloudflared trong cụm). */
    @Bean
    IpRanges trustedProxies(@Value("${cinema.trusted-proxies:}") List<String> cidrs) {
        return IpRanges.parse(cidrs.stream().allMatch(String::isBlank) ? IpRanges.PRIVATE : cidrs);
    }

    @Bean
    Clock clock() {
        return Clocks.micros();
    }
}
