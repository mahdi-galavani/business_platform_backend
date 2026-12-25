package com.weecan.platform;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;

/** پایگاه آزمایشی خالی یا دارای تاریخچه Flyway را برای آزمون‌های ادغام آماده می‌کند. */
public final class TestSchema {
    private TestSchema() { }

    public static synchronized void apply(DataSource dataSource) {
        var jdbc = new JdbcTemplate(dataSource);
        Integer history = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'
                """, Integer.class);
        Integer tables = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'
                """, Integer.class);
        if ((history == null || history == 0) && tables != null && tables > 0) {
            throw new IllegalStateException("Integration-test schema must be empty or have Flyway history");
        }
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .cleanDisabled(true).load().migrate();
    }
}
