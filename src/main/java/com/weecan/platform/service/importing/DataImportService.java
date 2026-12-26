package com.weecan.platform.service.importing;

import com.weecan.platform.dao.importing.ImportTableReader;


import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.academy.AcademyService;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.service.commerce.InventoryService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.purchasing.PurchasingService;
import com.weecan.platform.dao.JpaQueries;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** ورود داده را پیش‌نمایش می‌کند و پس از تأیید، همه ردیف‌ها را در یک تراکنش ثبت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class DataImportService {
    private final JpaQueries db;
    private final AuthorizationService authorization;
    private final InventoryService inventory;
    private final PurchasingService purchasing;
    private final AcademyService academy;

    public DataImportService(JpaQueries db, AuthorizationService authorization, InventoryService inventory,
            PurchasingService purchasing, AcademyService academy) {
        this.db = db; this.authorization = authorization; this.inventory = inventory;
        this.purchasing = purchasing; this.academy = academy;
    }

    public BatchSummary preview(TenantContext context, String typeName, String format, byte[] bytes) {
        permit(context, true);
        DataType type = type(typeName);
        domain(context, type);
        List<ImportTableReader.Row> table = ImportTableReader.read(format, bytes);
        List<String> header = table.getFirst().cells().stream().map(s -> s.strip().toLowerCase(Locale.ROOT)).toList();
        if (table.getFirst().number() != 1 || !header.equals(type.headers)) throw invalid("Unexpected header for " + type);
        List<StagedRow> rows = new ArrayList<>();
        for (var row : table.subList(1, table.size())) {
            List<String> cells = new ArrayList<>(row.cells().stream().map(String::strip).toList());
            boolean extra = cells.size() > type.headers.size();
            if (cells.stream().anyMatch(v -> v.length() > 60000)) throw invalid("Cell exceeds 60000 characters");
            while (cells.size() < 6) cells.add("");
            if (cells.size() > 6) cells = new ArrayList<>(cells.subList(0, 6));
            rows.add(new StagedRow(row.number(), cells, extra ? "Too many columns" : null));
        }
        List<StagedRow> checked = validate(context.tenantId().toString(), type, rows);
        long errors = checked.stream().filter(r -> r.error() != null).count();
        String t = context.tenantId().toString(), batch = id().toString();
        String status = errors == 0 ? "PREVIEW" : "INVALID";
        db.update("""
                INSERT INTO import_batch (tenant_id, id, data_type, source_format, status, row_count, error_count, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, t, batch, type.name(), format, status, checked.size(), errors, context.actorId().toString());
        for (StagedRow row : checked) {
            List<String> f = row.fields();
            db.update("""
                    INSERT INTO import_batch_row (tenant_id, batch_id, import_row_index, field_1, field_2, field_3,
                    field_4, field_5, field_6, error_text) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, t, batch, row.number(), f.get(0), f.get(1), f.get(2), f.get(3), f.get(4), f.get(5), row.error());
        }
        return new BatchSummary(UUID.fromString(batch), type.name(), status, checked.size(), errors);
    }

    /** پیش از ثبت، تکراری‌ها دوباره بررسی می‌شوند و هیچ ردیف موجودی بازنویسی نمی‌شود. */
    public BatchSummary commit(TenantContext context, UUID batchId) {
        permit(context, true);
        String t = context.tenantId().toString(), batch = requiredId(batchId);
        Object[] header = require("""
                SELECT data_type, status, row_count, error_count FROM import_batch WHERE tenant_id = ? AND id = ? FOR UPDATE
                """, t, batch);
        DataType type = type((String) header[0]);
        domain(context, type);
        if ("COMMITTED".equals(header[1])) return new BatchSummary(batchId, type.name(), "COMMITTED",
                ((Number) header[2]).longValue(), ((Number) header[3]).longValue());
        if (!"PREVIEW".equals(header[1])) throw new ResponseStatusException(HttpStatus.CONFLICT, "Batch is invalid");
        require("SELECT id FROM tenant WHERE id = ? FOR UPDATE", t);
        List<StagedRow> rows = db.list("""
                SELECT import_row_index, field_1, field_2, field_3, field_4, field_5, field_6, error_text
                FROM import_batch_row WHERE tenant_id = ? AND batch_id = ? ORDER BY import_row_index
                """, row -> new StagedRow(((Number) row[0]).intValue(),
                List.of((String) row[1], (String) row[2], (String) row[3], (String) row[4], (String) row[5], (String) row[6]),
                (String) row[7]), t, batch);
        List<StagedRow> checked = validate(t, type, rows);
        long errors = checked.stream().filter(r -> r.error() != null).count();
        if (errors > 0) {
            for (StagedRow row : checked) db.update("""
                    UPDATE import_batch_row SET error_text = ? WHERE tenant_id = ? AND batch_id = ? AND import_row_index = ?
                    """, row.error(), t, batch, row.number());
            db.update("UPDATE import_batch SET status = 'INVALID', error_count = ? WHERE tenant_id = ? AND id = ?", errors, t, batch);
            return new BatchSummary(batchId, type.name(), "INVALID", rows.size(), errors);
        }
        for (StagedRow row : checked) {
            List<String> f = row.fields();
            UUID created = switch (type) {
                case PRODUCTS -> inventory.product(context, null, new InventoryService.ProductInput(null, null, f.get(0),
                        f.get(1), null, f.get(2), decimal(f.get(3)), f.get(4).isEmpty() ? BigDecimal.ZERO : decimal(f.get(4)),
                        f.get(5), true));
                case SUPPLIERS -> purchasing.supplier(context, null, new PurchasingService.SupplierInput(null, f.get(0),
                        f.get(1).isEmpty() ? null : f.get(1), true));
                case COURSES -> academy.saveCourse(context, null, new AcademyService.CourseInput(f.get(0), f.get(1),
                        f.get(2), decimal(f.get(3)), f.get(4), null, null), batchId);
            };
            db.update("UPDATE import_batch_row SET created_id = ? WHERE tenant_id = ? AND batch_id = ? AND import_row_index = ?",
                    created.toString(), t, batch, row.number());
        }
        db.update("""
                UPDATE import_batch SET status = 'COMMITTED', committed_by = ?, committed_at = CURRENT_TIMESTAMP(6)
                WHERE tenant_id = ? AND id = ?
                """, context.actorId().toString(), t, batch);
        return new BatchSummary(batchId, type.name(), "COMMITTED", checked.size(), 0);
    }

    public List<Map<String, Object>> batches(TenantContext context) {
        permit(context, false);
        return rows("""
                SELECT id, data_type, source_format, status, row_count, error_count, created_at, committed_at
                FROM import_batch WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 500
                """, "id type format status rowCount errorCount createdAt committedAt", context.tenantId().toString());
    }
    public String template(TenantContext context, String typeName) {
        permit(context, false);
        DataType type = type(typeName);
        domain(context, type);
        return String.join(",", type.headers) + "\r\n";
    }
    public List<Map<String, Object>> details(TenantContext context, UUID batch) {
        permit(context, false);
        String t = context.tenantId().toString(), id = requiredId(batch);
        Object[] header = require("SELECT data_type FROM import_batch WHERE tenant_id = ? AND id = ?", t, id);
        domain(context, type((String) header[0]));
        return rows("""
                SELECT import_row_index, field_1, field_2, field_3, field_4, field_5, field_6, error_text, created_id
                FROM import_batch_row WHERE tenant_id = ? AND batch_id = ? ORDER BY import_row_index
                """, "rowNumber field1 field2 field3 field4 field5 field6 error createdId", t, id);
    }

    private List<StagedRow> validate(String t, DataType type, List<StagedRow> rows) {
        Map<String, Integer> counts = new HashMap<>();
        for (StagedRow row : rows) counts.merge(normalize(row.fields().getFirst()), 1, Integer::sum);
        List<StagedRow> result = new ArrayList<>();
        for (StagedRow row : rows) {
            List<String> f = row.fields(), errors = new ArrayList<>();
            if (row.error() != null) errors.add(row.error());
            String key = f.getFirst();
            if (counts.getOrDefault(normalize(key), 0) > 1) errors.add("Duplicate key in file");
            switch (type) {
                case PRODUCTS -> {
                    if (!key.matches("[A-Za-z0-9._-]{1,80}")) errors.add("Invalid SKU");
                    if (!length(f.get(1), 200) || !length(f.get(2), 40)) errors.add("Name and unit are required");
                    BigDecimal price = validMoney(f.get(3)), discount = f.get(4).isEmpty() ? BigDecimal.ZERO : validMoney(f.get(4));
                    if (price == null || discount == null || discount.compareTo(price) > 0) errors.add("Invalid price or discount");
                    if (!f.get(5).matches("[A-Z]{3}")) errors.add("Invalid currency");
                    if (db.count("SELECT COUNT(*) FROM catalog_product WHERE tenant_id = ? AND LOWER(sku) = LOWER(?)", t, key) > 0)
                        errors.add("SKU already exists");
                }
                case SUPPLIERS -> {
                    if (!length(key, 200) || f.get(1).length() > 500) errors.add("Invalid supplier name or terms");
                    if (db.count("SELECT COUNT(*) FROM purchase_supplier WHERE tenant_id = ? AND LOWER(name) = LOWER(?)", t, key) > 0)
                        errors.add("Supplier name already exists");
                }
                case COURSES -> {
                    if (!length(key, 200) || !length(f.get(1), 80) || f.get(2).length() > 60000) errors.add("Invalid course details");
                    if (validMoney(f.get(3)) == null || !f.get(4).matches("[A-Z]{3}")) errors.add("Invalid tuition or currency");
                    if (db.count("SELECT COUNT(*) FROM academy_course WHERE tenant_id = ? AND LOWER(title) = LOWER(?)", t, key) > 0)
                        errors.add("Course title already exists");
                }
            }
            result.add(new StagedRow(row.number(), f, errors.isEmpty() ? null : String.join("; ", errors)));
        }
        return result;
    }

    private void domain(TenantContext context, DataType type) {
        String module = switch (type) { case PRODUCTS -> "commerce"; case SUPPLIERS -> "purchasing"; case COURSES -> "academy"; };
        if (!authorization.hasTenantWidePermission(context.tenantId(), context.actorId(), module, module + ".manage"))
            throw new AccessDeniedException("Operation denied");
    }
    private void permit(TenantContext c, boolean write) {
        if (c == null || !authorization.hasTenantWidePermission(c.tenantId(), c.actorId(), "data-import",
                write ? "data-import.manage" : "data-import.read")) throw new AccessDeniedException("Operation denied");
    }
    private Object[] require(String sql, Object... args) {
        List<Object[]> rows = db.list(sql, row -> row, args);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }
    private List<Map<String, Object>> rows(String sql, String names, Object... args) {
        String[] keys = names.split(" ");
        return db.list(sql, row -> {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) result.put(keys[i], row[i]);
            return result;
        }, args);
    }
    private static BigDecimal validMoney(String s) {
        try {
            if (!s.matches("[0-9]{1,17}(\\.[0-9]{1,2})?")) return null;
            return new BigDecimal(s);
        } catch (RuntimeException e) { return null; }
    }
    private static BigDecimal decimal(String s) { return new BigDecimal(s); }
    private static boolean length(String s, int max) { return !s.isBlank() && s.length() <= max; }
    private static String normalize(String s) { return s.toLowerCase(Locale.ROOT); }
    private static String requiredId(UUID id) { if (id == null) throw invalid("Missing batch"); return id.toString(); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static DataType type(String name) {
        try { return DataType.valueOf(name); } catch (RuntimeException e) { throw invalid("Unknown data type"); }
    }
    private static ResponseStatusException invalid(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private enum DataType {
        PRODUCTS(List.of("sku", "name", "unit", "price", "discount", "currency")),
        SUPPLIERS(List.of("name", "paymentterms")),
        COURSES(List.of("title", "level", "syllabus", "tuition", "currency"));
        private final List<String> headers;
        DataType(List<String> headers) { this.headers = headers; }
    }
    private record StagedRow(int number, List<String> fields, String error) { }
    public record BatchSummary(UUID id, String type, String status, long rowCount, long errorCount) { }
}
