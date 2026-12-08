package com.cinema.booking.jobs;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Kết nối riêng bằng role booking_jobs (BYPASSRLS), CHỈ ĐỌC: quét việc xuyên rạp; ghi luôn đi qua giao dịch có tenant.
 * Cố ý không là bean DataSource/JdbcClient để không chen vào cấu hình mặc định.
 */
public class JobsDb implements AutoCloseable {

    private final HikariDataSource dataSource;
    private final JdbcClient jdbc;

    public JobsDb(String url, String username, String password) {
        this.dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setMaximumPoolSize(2);
        dataSource.setPoolName("jobs");
        dataSource.setReadOnly(true);
        this.jdbc = JdbcClient.create(dataSource);
    }

    public JdbcClient jdbc() {
        return jdbc;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
