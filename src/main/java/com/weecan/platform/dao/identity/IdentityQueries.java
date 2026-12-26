package com.weecan.platform.dao.identity;

import jakarta.persistence.EntityManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;

/** اجرای queryهای identity را از طریق EntityManager انجام می‌دهد و برای fixtureهای قدیمی JDBC را می‌پذیرد. */
public final class IdentityQueries {
    private final EntityManager entityManager;
    private final JdbcTemplate fixtureJdbc;

    public IdentityQueries(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager);
        this.fixtureJdbc = null;
    }

    public IdentityQueries(JdbcTemplate fixtureJdbc) {
        this.entityManager = null;
        this.fixtureJdbc = Objects.requireNonNull(fixtureJdbc);
    }

    public int update(String sql, Object... parameters) {
        if (fixtureJdbc != null) {
            return fixtureJdbc.update(sql, jdbcParameters(parameters));
        }
        var query = entityManager.createNativeQuery(sql);
        bind(query, parameters);
        return query.executeUpdate();
    }

    public Object scalar(String sql, Object... parameters) {
        if (fixtureJdbc != null) {
            return fixtureJdbc.queryForObject(sql, Object.class, jdbcParameters(parameters));
        }
        var query = entityManager.createNativeQuery(sql);
        bind(query, parameters);
        return query.getSingleResult();
    }

    public List<Object[]> rows(String sql, Object... parameters) {
        if (fixtureJdbc != null) {
            return fixtureJdbc.query(sql, (result, index) -> row(result), jdbcParameters(parameters));
        }
        var query = entityManager.createNativeQuery(sql);
        bind(query, parameters);
        return ((List<?>) query.getResultList()).stream()
                .map(value -> value instanceof Object[] values ? values : new Object[] { value })
                .toList();
    }

    private static Object[] row(ResultSet result) throws SQLException {
        int count = result.getMetaData().getColumnCount();
        Object[] values = new Object[count];
        for (int i = 0; i < count; i++) {
            values[i] = result.getObject(i + 1);
        }
        return values;
    }

    private static Object[] jdbcParameters(Object[] parameters) {
        Object[] normalized = parameters.clone();
        for (int i = 0; i < normalized.length; i++) {
            if (normalized[i] instanceof java.time.Instant instant) {
                normalized[i] = java.sql.Timestamp.from(instant);
            }
        }
        return normalized;
    }

    private static void bind(jakarta.persistence.Query query, Object[] parameters) {
        for (int i = 0; i < parameters.length; i++) {
            query.setParameter(i + 1, parameters[i]);
        }
    }
}
