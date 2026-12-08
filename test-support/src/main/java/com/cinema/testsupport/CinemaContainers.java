package com.cinema.testsupport;

import java.nio.file.Path;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/** Postgres + Redis dùng chung cho mọi test trong một JVM. */
@TestConfiguration(proxyBeanMethods = false)
public class CinemaContainers {

    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))
            .withDatabaseName("cinema")
            .withUsername("postgres")
            .withPassword("postgres")
            .withCopyFileToContainer(MountableFile.forHostPath(initScript()), "/docker-entrypoint-initdb.d/00-init.sql");

    public static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
            .withExposedPorts(6379);

    static {
        Startables.deepStart(POSTGRES, REDIS).join();
    }

    @Bean
    DynamicPropertyRegistrar cinemaContainerProperties() {
        return registry -> {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
            registry.add("cinema.jobs.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.data.redis.host", REDIS::getHost);
            registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        };
    }

    public static String jdbcUrl() {
        return POSTGRES.getJdbcUrl();
    }

    // Test chạy với thư mục làm việc là thư mục module, init script nằm ở gốc repo.
    private static Path initScript() {
        Path p = Path.of("..", "db", "init", "00-init.sql");
        return p.toFile().exists() ? p : Path.of("db", "init", "00-init.sql");
    }
}
