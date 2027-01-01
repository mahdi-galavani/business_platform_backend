package com.weecan.platform.service.storefront;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** Stores validated photos in the product transaction. Only URLs appear in catalog responses. */
@Service
public class StorefrontPhotos {
    private static final String PREFIX = "/api/v1/public/storefront/photos/";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public StorefrontPhotos(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Keep existing URLs only if they already belong to this product. First photo is the cover. */
    public void replace(String tenant, String product, List<String> input) {
        replace(tenant, product, input, false);
    }

    public void replaceCourse(String tenant, String course, List<String> input) {
        replace(tenant, course, input, true);
    }

    private void replace(String tenant, String product, List<String> input, boolean course) {
        if (input == null) return;
        if (input.size() > 5) throw invalid();
        var previous = jdbc.queryForObject(course ? """
                SELECT COALESCE(gallery_json,JSON_ARRAY()) FROM academy_course WHERE tenant_id=? AND id=? FOR UPDATE
                """ : """
                SELECT COALESCE(gallery_json,IF(image IS NULL,JSON_ARRAY(),JSON_ARRAY(image)))
                FROM storefront_product WHERE tenant_id=? AND id=? FOR UPDATE
                """, String.class, tenant, product);
        List<String> current = List.of(json.readValue(previous, String[].class));
        List<String> gallery = new ArrayList<>();
        for (String item : input) {
            if (item == null || item.isBlank()) throw invalid();
            if (current.contains(item)) gallery.add(item);
            else if (item.startsWith("data:image/")) gallery.add(store(tenant, product, item, course));
            else if (!course && item.length() <= 500 && (item.startsWith("https://") || item.startsWith("/images/")))
                gallery.add(item);
            else throw invalid();
        }
        if (course) jdbc.update("UPDATE academy_course SET gallery_json=? WHERE tenant_id=? AND id=?",
                json.writeValueAsString(gallery), tenant, product);
        else jdbc.update("UPDATE storefront_product SET image=?,gallery_json=? WHERE tenant_id=? AND id=?",
                gallery.isEmpty() ? null : gallery.getFirst(), json.writeValueAsString(gallery), tenant, product);
        for (String url : current) {
            if (url.startsWith(PREFIX) && !gallery.contains(url))
                jdbc.update(course ? "DELETE FROM academy_photo WHERE tenant_id=? AND course_id=? AND id=?"
                        : "DELETE FROM storefront_photo WHERE tenant_id=? AND product_id=? AND id=?",
                        tenant, product, url.substring(PREFIX.length()));
        }
    }

    private String store(String tenant, String product, String source, boolean course) {
        if (source.length() > 2800000 || !(source.startsWith("data:image/jpeg;base64,")
                || source.startsWith("data:image/png;base64,"))) throw invalid();
        try {
            byte[] bytes = Base64.getDecoder().decode(source.substring(source.indexOf(',') + 1));
            if (bytes.length > 2097152) throw invalid();
            try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw invalid();
                var reader = readers.next();
                try {
                    reader.setInput(stream);
                    String format = reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                    if (!List.of("jpeg","png").contains(format)
                            || (long) reader.getWidth(0) * reader.getHeight(0) > 12000000) throw invalid();
                    var output = new ByteArrayOutputStream();
                    if (!ImageIO.write(reader.read(0), format, output) || output.size() > 8000000) throw invalid();
                    String id = UUID.randomUUID().toString();
                    jdbc.update(course ? "INSERT INTO academy_photo(id,tenant_id,course_id,content_type,payload) VALUES (?,?,?,?,?)"
                            : "INSERT INTO storefront_photo(id,tenant_id,product_id,content_type,payload) VALUES (?,?,?,?,?)",
                            id, tenant, product, "image/" + format, output.toByteArray());
                    return PREFIX + id;
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | IllegalArgumentException failure) {
            throw invalid();
        }
    }

    public record Photo(String type, byte[] bytes) {}

    public Photo publicPhoto(UUID id) {
        return jdbc.query("""
                SELECT photo.content_type,photo.payload FROM storefront_photo photo
                JOIN storefront_product product ON product.tenant_id=photo.tenant_id AND product.id=photo.product_id
                JOIN tenant t ON t.id=photo.tenant_id AND t.status='ACTIVE'
                JOIN tenant_module m ON m.tenant_id=t.id AND m.module_key='commerce' AND m.enabled=TRUE
                WHERE photo.id=? AND product.active=TRUE AND product.deleted_at IS NULL
                UNION ALL
                SELECT photo.content_type,photo.payload FROM academy_photo photo
                WHERE photo.id=? AND EXISTS (SELECT 1 FROM academy_visible_class v
                    WHERE v.tenant_id=photo.tenant_id AND v.course_id=photo.course_id)
                """, (rs,index) -> new Photo(rs.getString(1), rs.getBytes(2)), id.toString(), id.toString())
                .stream().findFirst().orElseThrow(() -> StorefrontException.notFound("PHOTO_MISSING","تصویر پیدا نشد."));
    }

    private static StorefrontException invalid() {
        return StorefrontException.badRequest("INVALID_PHOTO","حداکثر ۵ عکس JPEG یا PNG، هر عکس تا ۲ مگابایت و ۱۲ مگاپیکسل مجاز است.");
    }
}
