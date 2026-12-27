package com.cinema.paymock.config;

import com.cinema.common.time.Clocks;
import com.cinema.common.web.ErrorResponses;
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
import org.springframework.security.web.firewall.HttpStatusRequestRejectedHandler;
import org.springframework.security.web.firewall.RequestRejectedHandler;

@Configuration
public class PaymockConfig {

    @Bean
    SecurityFilterChain security(HttpSecurity http, @Value("${cinema.internal-token}") String internalToken,
                                 @Value("${paymock.chaos-enabled:false}") boolean chaosEnabled) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .addFilterBefore(new InternalTokenFilter(internalToken), BasicAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a.requestMatchers("/internal/**").hasRole(InternalTokenFilter.ROLE));
        if (chaosEnabled) {
            http.authorizeHttpRequests(a -> a.requestMatchers("/admin/**").hasRole("ADMIN").anyRequest().permitAll())
                    .httpBasic(Customizer.withDefaults());
        } else {
            // Không bật Basic: có nó thì chỉ cần gửi mật khẩu sai là nhận 401, lộ ra là có trang quản trị.
            http.authorizeHttpRequests(a -> a.requestMatchers("/admin/**").denyAll().anyRequest().permitAll())
                    .exceptionHandling(e -> e.authenticationEntryPoint(
                            (req, res, ex) -> ErrorResponses.write(res, 404, "NOT_FOUND", "Không tìm thấy")));
        }
        return http.build();
    }

    /** Đường dẫn viết lạ (//admin, /admin;x) bị chặn trước các luật trên; tắt nút vặn thì cũng trả 404 như mọi trang không có. */
    @Bean
    RequestRejectedHandler rejectedPaths(@Value("${paymock.chaos-enabled:false}") boolean chaosEnabled) {
        return new HttpStatusRequestRejectedHandler(chaosEnabled ? 400 : 404);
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
