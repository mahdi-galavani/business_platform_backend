package com.weecan.platform.service.identity;

import com.weecan.platform.dao.identity.IdentityQueries;


import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** تلاش‌های ناموفق ورود را محدود می‌کند تا از حدس‌زدن گذرواژه جلوگیری شود. */
public final class LoginRateLimiter {
    private final IdentityQueries queries;
    private final TransactionTemplate transaction;
    private final int accountLimit;
    private final int globalLimit;

    public LoginRateLimiter(JdbcTemplate jdbc, PlatformTransactionManager manager, int accountLimit, int globalLimit) {
        this(new IdentityQueries(jdbc), manager, accountLimit, globalLimit);
    }

    public LoginRateLimiter(IdentityQueries queries, PlatformTransactionManager manager, int accountLimit, int globalLimit) {
        if (accountLimit < 1 || globalLimit < accountLimit) {
            throw new IllegalArgumentException("Invalid login rate limits");
        }
        this.queries = queries;
        this.transaction = new TransactionTemplate(manager);
        this.accountLimit = accountLimit;
        this.globalLimit = globalLimit;
    }

    public boolean acquire(String username) {
        String normalized = username == null ? "" : username.toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z0-9._@+\\-]{1,200}")) {
            normalized = "invalid-input";
        }
        String accountKey = key("account:" + normalized);
        return Boolean.TRUE.equals(transaction.execute(status -> {
            int globalAttempts = increment(key("global"));
            if (globalAttempts > globalLimit) {
                return false;
            }
            int accountAttempts = increment(accountKey);
            return accountAttempts <= accountLimit;
        }));
    }

    private int increment(String bucket) {
        queries.update("""
                INSERT INTO login_rate_limit (bucket_key, window_started_at, attempt_count)
                VALUES (?, CURRENT_TIMESTAMP(6), 1)
                ON DUPLICATE KEY UPDATE
                  attempt_count = IF(window_started_at <= CURRENT_TIMESTAMP(6) - INTERVAL 15 MINUTE,
                      1, LEAST(attempt_count + 1, 2147483647)),
                  window_started_at = IF(window_started_at <= CURRENT_TIMESTAMP(6) - INTERVAL 15 MINUTE,
                      CURRENT_TIMESTAMP(6), window_started_at)
                """, bucket);
        return ((Number) queries.scalar("SELECT attempt_count FROM login_rate_limit WHERE bucket_key = ?", bucket)).intValue();
    }

    private static String key(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
