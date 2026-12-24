package com.weecan.platform;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** Builds an isolated integration-test schema from the manually maintained bootstrap SQL files. */
public final class TestSchema {
    private static final String MARKER_TABLE = "platform_schema_bootstrap";
    private static final Pattern VERSION = Pattern.compile("V(\\d+)_.*\\.sql");

    private TestSchema() { }

    public static synchronized void apply(DataSource dataSource) {
        var jdbc = new JdbcTemplate(dataSource);
        Integer markerExists = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_name = ?
                """, Integer.class, MARKER_TABLE);
        if (markerExists != null && markerExists > 0) {
            return;
        }

        Integer existingTables = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'
                """, Integer.class);
        if (existingTables != null && existingTables > 0) {
            throw new IllegalStateException("Integration-test schema must be empty before bootstrap");
        }

        try {
            Resource[] scripts = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:schema-bootstrap/V*.sql");
            if (scripts.length == 0) {
                throw new IllegalStateException("No schema bootstrap SQL files were found on the test classpath");
            }
            Arrays.sort(scripts, Comparator.comparingInt(TestSchema::versionOf));
            var populator = new ResourceDatabasePopulator(scripts);
            populator.setContinueOnError(false);
            populator.execute(dataSource);
            jdbc.execute("CREATE TABLE " + MARKER_TABLE + " (id TINYINT PRIMARY KEY)");
            jdbc.update("INSERT INTO " + MARKER_TABLE + " (id) VALUES (1)");
        } catch (IOException failure) {
            throw new IllegalStateException("Could not load schema bootstrap SQL files", failure);
        }
    }

    private static int versionOf(Resource resource) {
        Matcher match = VERSION.matcher(resource.getFilename());
        if (!match.matches()) {
            throw new IllegalStateException("Invalid schema bootstrap filename: " + resource.getFilename());
        }
        return Integer.parseInt(match.group(1));
    }
}
