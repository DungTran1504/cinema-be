package com.cinema.booking.jobs;

import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
public class JobsConfig {

    @Bean(destroyMethod = "close")
    JobsDb jobsDb(@Value("${cinema.jobs.datasource.url:${spring.datasource.url}}") String url,
                  @Value("${cinema.jobs.datasource.username}") String username,
                  @Value("${cinema.jobs.datasource.password}") String password) {
        return new JobsDb(url, username, password);
    }

    /** Tắt trong test (cinema.jobs.enabled=false) để gọi run() trực tiếp. */
    @Configuration
    @EnableScheduling
    @EnableSchedulerLock(defaultLockAtMostFor = "PT1M")
    @ConditionalOnProperty(name = "cinema.jobs.enabled", havingValue = "true", matchIfMissing = true)
    static class Scheduling {

        @Bean
        LockProvider lockProvider(DataSource dataSource) {
            return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                    .withJdbcTemplate(new JdbcTemplate(dataSource))
                    .withTableName("shedlock")
                    .usingDbTime()
                    .build());
        }
    }
}
