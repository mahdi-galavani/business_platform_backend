package com.weecan.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class LoginRateLimiterIntegrationTest {
    @Test
    void accountLimitIsAtomicAcrossConcurrentAttempts() throws Exception {
        String url = System.getenv("MYSQL_TEST_URL");
        String adminUser = System.getenv("MYSQL_TEST_USERNAME");
        String adminPassword = System.getenv("MYSQL_TEST_PASSWORD");
        String identityUser = System.getenv("MYSQL_IDENTITY_TEST_USERNAME");
        String identityPassword = System.getenv("MYSQL_IDENTITY_TEST_PASSWORD");
        Assumptions.assumeTrue(url != null && adminUser != null && adminPassword != null
                && identityUser != null && identityPassword != null);
        Flyway.configure().dataSource(new DriverManagerDataSource(url, adminUser, adminPassword)).load().migrate();
        var source = new DriverManagerDataSource(url, identityUser, identityPassword);
        var limiter = new LoginRateLimiter(new JdbcTemplate(source), new DataSourceTransactionManager(source), 4, 3000);
        String username = "rate-" + UUID.randomUUID();
        var results = new ArrayList<java.util.concurrent.Future<Boolean>>();
        try (var executor = Executors.newFixedThreadPool(12)) {
            for (int attempt = 0; attempt < 20; attempt++) {
                results.add(executor.submit(() -> limiter.acquire(username)));
            }
            int accepted = 0;
            for (var result : results) {
                if (result.get()) {
                    accepted++;
                }
            }
            assertThat(accepted).isEqualTo(4);
        }
        assertThat(limiter.acquire(username.toUpperCase(java.util.Locale.ROOT))).isFalse();
        assertThat(limiter.acquire("another-" + UUID.randomUUID())).isTrue();
        var admin = new JdbcTemplate(new DriverManagerDataSource(url, adminUser, adminPassword));
        admin.update("UPDATE login_rate_limit SET window_started_at = CURRENT_TIMESTAMP(6) - INTERVAL 16 MINUTE WHERE bucket_key = SHA2(?, 256)", "account:" + username);
        assertThat(limiter.acquire(username)).isTrue();
    }
}
