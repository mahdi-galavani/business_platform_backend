package com.weecan.platform.shared;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/** اجرای queryهای native پارامتری Hibernate و تبدیل نتیجه آن‌ها را برای سرویس‌ها یک‌دست می‌کند. */
@Component
public class JpaQueries {
    @PersistenceContext
    private EntityManager entityManager;

    public int update(String sql, Object... parameters) {
        var query = entityManager.createNativeQuery(sql);
        bind(query, parameters);
        return query.executeUpdate();
    }

    public long count(String sql, Object... parameters) {
        var query = entityManager.createNativeQuery(sql);
        bind(query, parameters);
        return ((Number) query.getSingleResult()).longValue();
    }

    public Object scalar(String sql, Object... parameters) {
        var query = entityManager.createNativeQuery(sql);
        bind(query, parameters);
        return query.getSingleResult();
    }

    public <T> List<T> list(String sql, Function<Object[], T> mapper, Object... parameters) {
        var query = entityManager.createNativeQuery(sql);
        bind(query, parameters);
        return ((List<?>) query.getResultList()).stream().map(value -> mapper.apply(
                value instanceof Object[] values ? values : new Object[]{value})).toList();
    }

    private static void bind(jakarta.persistence.Query query, Object... parameters) {
        for (int i = 0; i < parameters.length; i++) query.setParameter(i + 1, parameters[i]);
    }
}
