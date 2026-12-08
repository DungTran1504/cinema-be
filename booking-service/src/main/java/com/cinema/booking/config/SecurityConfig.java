package com.cinema.booking.config;

import com.cinema.common.security.CinemaSecurity;
import com.cinema.common.tenant.TenantFilter;
import com.cinema.common.tenant.TenantResolver;
import com.cinema.common.web.InternalTokenFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, TenantResolver resolver, @Value("${cinema.internal-token}") String internalToken)
            throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/internal/**").hasRole(InternalTokenFilter.ROLE)
                        .requestMatchers("/actuator/health/**", "/actuator/prometheus", "/error",
                                "/api/v1/booking/payments/webhook", "/api/v1/booking/showtimes/**", "/api/v1/booking/holds/**",
                                "/api/v1/booking/holds", "/api/v1/booking/orders/**", "/api/v1/booking/orders",
                                "/api/v1/booking/tickets/lookup").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(CinemaSecurity.jwtAuthenticationConverter())))
                .addFilterBefore(new InternalTokenFilter(internalToken), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new TenantFilter(resolver), BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
