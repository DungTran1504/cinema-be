package com.cinema.paymock.config;

import com.cinema.common.time.Clocks;
import com.cinema.common.web.InternalTokenFilter;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

@Configuration
public class PaymockConfig {

    @Bean
    SecurityFilterChain security(HttpSecurity http, @Value("${cinema.internal-token}") String internalToken) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(a -> a.requestMatchers("/internal/**").hasRole(InternalTokenFilter.ROLE)
                        .requestMatchers("/admin/**").hasRole("ADMIN").anyRequest().permitAll())
                .httpBasic(Customizer.withDefaults())
                .addFilterBefore(new InternalTokenFilter(internalToken), BasicAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    InMemoryUserDetailsManager admins(@Value("${paymock.admin.user}") String user, @Value("${paymock.admin.password}") String password) {
        return new InMemoryUserDetailsManager(User.withUsername(user).password("{noop}" + password).roles("ADMIN").build());
    }

    @Bean
    Clock clock() {
        return Clocks.micros();
    }

    /** Tắt trong test để gọi WebhookDispatcher.tick() trực tiếp. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "paymock.dispatcher.enabled", havingValue = "true", matchIfMissing = true)
    static class Scheduling {
    }
}
