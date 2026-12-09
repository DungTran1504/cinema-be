package com.cinema.core.config;

import com.cinema.common.security.CinemaSecurity;
import com.cinema.common.tenant.TenantAwareTransactionManager;
import com.cinema.common.tenant.TenantFilter;
import com.cinema.common.tenant.TenantResolver;
import com.cinema.common.time.Clocks;
import com.cinema.common.web.InternalTokenFilter;
import com.cinema.common.web.IpRanges;
import java.time.Clock;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, TenantResolver resolver, @Value("${cinema.internal-token}") String internalToken)
            throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/internal/**").hasRole(InternalTokenFilter.ROLE)
                        .requestMatchers("/api/v1/core/auth/**", "/api/v1/core/public/**",
                                "/actuator/health/**", "/actuator/prometheus", "/error").permitAll()
                        .requestMatchers("/api/v1/core/platform/**").hasRole("PLATFORM_ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(CinemaSecurity.jwtAuthenticationConverter())))
                .addFilterBefore(new InternalTokenFilter(internalToken), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new TenantFilter(resolver), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    TenantAwareTransactionManager transactionManager(DataSource dataSource) {
        return new TenantAwareTransactionManager(dataSource);
    }

    @Bean
    IpRanges trustedProxies(@Value("${cinema.trusted-proxies:}") List<String> cidrs) {
        return IpRanges.parse(cidrs.stream().allMatch(String::isBlank) ? IpRanges.PRIVATE : cidrs);
    }

    @Bean
    Clock clock() {
        return Clocks.micros();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
