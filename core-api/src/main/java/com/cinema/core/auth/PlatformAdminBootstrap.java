package com.cinema.core.auth;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Tạo tài khoản chủ nền tảng đầu tiên từ cấu hình nếu chưa có. */
@Component
class PlatformAdminBootstrap implements ApplicationRunner {

    private final UserAccounts users;
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final String email;
    private final String password;

    PlatformAdminBootstrap(UserAccounts users, JdbcClient jdbc, PasswordEncoder passwords,
                           @Value("${cinema.bootstrap.platform-admin.email:}") String email,
                           @Value("${cinema.bootstrap.platform-admin.password:}") String password) {
        this.users = users;
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            return;
        }
        long admins = jdbc.sql("select count(*) from user_account where 'PLATFORM_ADMIN' = any(roles)").query(Long.class).single();
        if (admins == 0 && !users.emailExists(email)) {
            users.insert(UUID.randomUUID(), null, email, "Chủ nền tảng", passwords.encode(password), List.of("PLATFORM_ADMIN"), List.of());
        }
    }
}
