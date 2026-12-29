package com.weecan.platform.service.storefront;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Seeds the demo storefront catalog (products, courses, editorial content, methods, coupons, reviews) for a
 * tenant that has no storefront catalog yet. Intended for local/dev bootstrap only.
 */
@Service
public class StorefrontSeedService {
    private static final Logger log = LoggerFactory.getLogger(StorefrontSeedService.class);
    private static final String RESOURCE = "storefront/fandogh-seed.json";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public StorefrontSeedService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Must be called inside an active transaction. Returns true when seed data was inserted. */
    public boolean seedIfEmpty(String tenantId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM storefront_product WHERE tenant_id = ?",
                Integer.class, tenantId);
        if (count != null && count > 0) return false;
        JsonNode root;
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            root = json.readTree(in);
        } catch (IOException missing) {
            throw new IllegalStateException("Unable to read storefront seed resource " + RESOURCE, missing);
        }
        seedProducts(tenantId, root.path("products"));
        seedCourses(tenantId, root.path("courses"));
        seedArticles(tenantId, root.path("articles"));
        seedTestimonials(tenantId, root.path("testimonials"));
        seedShippingMethods(tenantId, root.path("shippingMethods"));
        seedPaymentMethods(tenantId, root.path("paymentMethods"));
        seedCoupons(tenantId, root.path("coupons"));
        seedReviews(tenantId, root.path("reviews"));
        log.info("Seeded storefront catalog for tenant {}", tenantId);
        return true;
    }

    private void seedProducts(String tenantId, JsonNode items) {
        int order = 0;
        for (JsonNode item : items) {
            jdbc.update("""
                    INSERT INTO storefront_product (tenant_id, id, sku, name, category, subtitle, type, price,
                        old_price, rating, reviews_count, tag, in_stock, stock_count, image, visual_tone,
                        variants_json, specs_json, benefits_json, description, sort_order, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    """, tenantId, text(item, "id"), text(item, "sku"), text(item, "name"), text(item, "category"),
                    text(item, "subtitle"), text(item, "type"), item.path("price").asLong(), nullableLong(item, "oldPrice"),
                    text(item, "rating"), item.path("reviews").asInt(0), text(item, "tag"),
                    item.path("inStock").asBoolean(true), item.path("stockCount").asInt(0), text(item, "image"),
                    text(item, "visualTone"), write(item.path("variants")), write(item.path("specs")),
                    write(item.path("benefits")), text(item, "description"), order++);
        }
    }

    private void seedCourses(String tenantId, JsonNode items) {
        int order = 0;
        for (JsonNode item : items) {
            jdbc.update("""
                    INSERT INTO storefront_course (tenant_id, id, code, title, category, level, format, hours,
                        lessons, price, old_price, rating, students, instructor, instructor_role, tag, image,
                        cover_tone, next_cohort, summary, syllabus_json, sort_order, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    """, tenantId, text(item, "id"), text(item, "code"), text(item, "title"), text(item, "category"),
                    text(item, "level"), text(item, "format"), item.path("hours").asInt(0),
                    item.path("lessons").asInt(0), item.path("price").asLong(), nullableLong(item, "oldPrice"),
                    text(item, "rating"), item.path("students").asInt(0), text(item, "instructor"),
                    text(item, "instructorRole"), text(item, "tag"), text(item, "image"), text(item, "coverTone"),
                    text(item, "nextCohort"), text(item, "summary"), write(item.path("syllabus")), order++);
        }
    }

    private void seedArticles(String tenantId, JsonNode items) {
        int order = 0;
        for (JsonNode item : items) {
            jdbc.update("""
                    INSERT INTO storefront_article (tenant_id, id, category, title, read_time, date_label, excerpt,
                        sort_order, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    """, tenantId, text(item, "id"), text(item, "category"), text(item, "title"),
                    text(item, "readTime"), text(item, "date"), text(item, "excerpt"), order++);
        }
    }

    private void seedTestimonials(String tenantId, JsonNode items) {
        int order = 0;
        for (JsonNode item : items) {
            jdbc.update("""
                    INSERT INTO storefront_testimonial (tenant_id, id, name, role, organization, quote, sort_order, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, TRUE)
                    """, tenantId, text(item, "id"), text(item, "name"), text(item, "role"),
                    text(item, "organization"), text(item, "quote"), order++);
        }
    }

    private void seedShippingMethods(String tenantId, JsonNode items) {
        int order = 0;
        for (JsonNode item : items) {
            jdbc.update("""
                    INSERT INTO storefront_shipping_method (tenant_id, id, code, title, description, eta_label,
                        base_fee, free_over, requires_date_slot, time_slots_json, sort_order, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    """, tenantId, text(item, "id"), text(item, "code"), text(item, "title"),
                    text(item, "description"), text(item, "etaLabel"), item.path("baseFee").asLong(),
                    nullableLong(item, "freeOver"), item.path("requiresDateSlot").asBoolean(false),
                    write(item.path("availableTimeSlots")), order++);
        }
    }

    private void seedPaymentMethods(String tenantId, JsonNode items) {
        int order = 0;
        for (JsonNode item : items) {
            JsonNode bank = item.get("bankDetails");
            jdbc.update("""
                    INSERT INTO storefront_payment_method (tenant_id, id, code, title, description, badge,
                        bank_details_json, sort_order, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    """, tenantId, text(item, "id"), text(item, "code"), text(item, "title"),
                    text(item, "description"), text(item, "badge"),
                    bank == null || bank.isNull() ? null : write(bank), order++);
        }
    }

    private void seedCoupons(String tenantId, JsonNode items) {
        for (JsonNode item : items) {
            jdbc.update("""
                    INSERT INTO storefront_coupon (tenant_id, code, title, type, value, min_subtotal, max_discount,
                        usage_limit, used_count, expires_at, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, TRUE)
                    """, tenantId, text(item, "code").toUpperCase(java.util.Locale.ROOT), text(item, "title"),
                    text(item, "type"), item.path("value").asLong(), item.path("minSubtotal").asLong(0),
                    nullableLong(item, "maxDiscount"), item.hasNonNull("usageLimit") ? item.get("usageLimit").asInt() : null,
                    item.hasNonNull("expiresAt") ? Timestamp.from(Instant.parse(item.get("expiresAt").asText())) : null);
        }
    }

    private void seedReviews(String tenantId, JsonNode items) {
        for (JsonNode item : items) {
            String productId = text(item, "productId");
            Integer productExists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM storefront_product WHERE tenant_id = ? AND id = ?",
                    Integer.class, tenantId, productId);
            if (productExists == null || productExists == 0) continue;
            Timestamp createdAt = item.hasNonNull("createdAt")
                    ? Timestamp.from(Instant.parse(item.get("createdAt").asText())) : Timestamp.from(Instant.now());
            jdbc.update("""
                    INSERT INTO storefront_product_review (tenant_id, id, product_id, user_id, author_name, rating,
                        comment, verified_purchase, created_at)
                    VALUES (?, ?, ?, NULL, ?, ?, ?, ?, ?)
                    """, tenantId, text(item, "id"), productId, text(item, "authorName"), item.path("rating").asInt(5),
                    text(item, "comment"), item.path("verifiedPurchase").asBoolean(false), createdAt);
        }
    }

    private String write(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (tools.jackson.core.JacksonException invalid) {
            throw new IllegalStateException("Invalid storefront seed JSON", invalid);
        }
    }

    private static String text(JsonNode item, String field) {
        JsonNode value = item.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Long nullableLong(JsonNode item, String field) {
        JsonNode value = item.get(field);
        return value == null || value.isNull() ? null : value.asLong();
    }
}
