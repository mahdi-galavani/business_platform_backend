package com.weecan.platform.service.catalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/** Read-only public catalog projection. It deliberately omits tenant and customer data. */
@Service
public class PublicCatalogService {
    private final JdbcTemplate jdbc;

    public PublicCatalogService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Product> products(String slug) {
        requireSlug(slug);
        List<Product> rows = jdbc.query("""
                SELECT p.id, p.name, category.name, p.variant_label, p.unit_name, p.price,
                       p.discount_amount, p.currency,
                       COALESCE(SUM(balance.on_hand - balance.reserved), 0) AS available_quantity
                FROM tenant_branding_profile branding
                JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                JOIN tenant_module module ON module.tenant_id = tenant.id
                  AND module.module_key = 'commerce' AND module.enabled = TRUE
                JOIN catalog_product p ON p.tenant_id = tenant.id AND p.active = TRUE
                LEFT JOIN catalog_category category ON category.tenant_id = p.tenant_id AND category.id = p.category_id
                LEFT JOIN inventory_balance balance ON balance.tenant_id = p.tenant_id AND balance.product_id = p.id
                WHERE branding.public_slug = ?
                GROUP BY p.id, p.name, category.name, p.variant_label, p.unit_name, p.price,
                         p.discount_amount, p.currency
                ORDER BY category.name, p.name
                LIMIT 500
                """, (rs, row) -> new Product(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getString(8),
                rs.getBigDecimal(9)), slug);
        requirePublicTenant(slug, rows.isEmpty());
        return rows;
    }

    public List<Course> courses(String slug) {
        requireSlug(slug);
        List<Course> rows = jdbc.query("""
                SELECT course.id, course.title, course.level_name, course.syllabus,
                       COALESCE(course_class.tuition, course.tuition), COALESCE(course_class.currency, course.currency),
                       course_class.id, instructor.display_name, term.starts_on, term.ends_on,
                       CASE WHEN course_class.id IS NULL THEN NULL ELSE course_class.capacity - COALESCE(enrollments.count, 0) END
                FROM tenant_branding_profile branding
                JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                JOIN tenant_module module ON module.tenant_id = tenant.id
                  AND module.module_key = 'academy' AND module.enabled = TRUE
                JOIN academy_course course ON course.tenant_id = tenant.id
                LEFT JOIN academy_class course_class ON course_class.tenant_id = course.tenant_id
                  AND course_class.course_id = course.id AND course_class.status = 'OPEN'
                  AND EXISTS (SELECT 1 FROM academy_term current_term WHERE current_term.tenant_id = course_class.tenant_id
                    AND current_term.id = course_class.term_id AND current_term.ends_on >= CURRENT_DATE)
                LEFT JOIN academy_person instructor ON instructor.tenant_id = course_class.tenant_id
                  AND instructor.id = course_class.instructor_id AND instructor.instructor = TRUE
                LEFT JOIN academy_term term ON term.tenant_id = course_class.tenant_id AND term.id = course_class.term_id
                LEFT JOIN (
                    SELECT tenant_id, class_id, COUNT(*) AS count
                    FROM academy_enrollment WHERE status = 'ENROLLED' GROUP BY tenant_id, class_id
                ) enrollments ON enrollments.tenant_id = course_class.tenant_id AND enrollments.class_id = course_class.id
                WHERE branding.public_slug = ?
                ORDER BY course.title, term.starts_on
                LIMIT 500
                """, (rs, row) -> new Course(UUID.fromString(rs.getString(7) == null ? rs.getString(1) : rs.getString(7)), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getBigDecimal(5), rs.getString(6), uuid(rs.getString(7)), rs.getString(8),
                localDate(rs.getObject(9)), localDate(rs.getObject(10)), integer(rs.getObject(11))), slug);
        requirePublicTenant(slug, rows.isEmpty());
        return rows;
    }

    private void requirePublicTenant(String slug, boolean noCatalogRows) {
        if (noCatalogRows) {
            Integer count = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM tenant_branding_profile branding
                    JOIN tenant ON tenant.id = branding.tenant_id AND tenant.status = 'ACTIVE'
                    WHERE branding.public_slug = ?
                    """, Integer.class, slug);
            if (count == null || count == 0) throw notFound();
        }
    }
    private static void requireSlug(String slug) {
        if (slug == null || !slug.matches("[a-z0-9](?:[a-z0-9-]{0,78}[a-z0-9])?")) throw notFound();
    }
    private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static UUID uuid(String value) { return value == null ? null : UUID.fromString(value); }
    private static Integer integer(Object value) { return value == null ? null : ((Number) value).intValue(); }
    private static LocalDate localDate(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate date) return date;
        if (value instanceof java.sql.Date date) return date.toLocalDate();
        throw new IllegalStateException("Unexpected database date type");
    }

    public record Product(UUID id, String name, String category, String variantLabel, String unitName,
            BigDecimal price, BigDecimal discountAmount, String currency, BigDecimal availableQuantity) { }
    public record Course(UUID id, String title, String level, String syllabus, BigDecimal tuition, String currency,
            UUID classId, String instructorName, LocalDate startsOn, LocalDate endsOn, Integer availableSeats) { }
}
