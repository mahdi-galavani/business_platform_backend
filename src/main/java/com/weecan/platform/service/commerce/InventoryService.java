package com.weecan.platform.service.commerce;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.math.BigDecimal;
import java.util.ArrayList;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.web.server.ResponseStatusException;

/** کالا، محل نگهداری و گردش موجودی را در محدوده سازمان مدیریت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class InventoryService {
    private final JpaQueries db;
    private final AuthorizationService authorization;

    public InventoryService(JpaQueries db, AuthorizationService authorization) {
        this.db = db;
        this.authorization = authorization;
    }

    public UUID category(TenantContext context, String name) {
        permit(context, "commerce.manage");
        UUID id = id();
        db.update("INSERT INTO catalog_category (tenant_id, id, name) VALUES (?, ?, ?)",
                tenant(context), id.toString(), text(name, 200));
        return id;
    }

    public UUID product(TenantContext context, UUID id, ProductInput input) {
        permit(context, "commerce.manage");
        if (input == null || input.price() == null || input.discountAmount() == null
                || input.price().signum() < 0 || input.price().scale() > 2
                || input.price().precision() - input.price().scale() > 17
                || input.discountAmount().signum() < 0 || input.discountAmount().scale() > 2
                || input.discountAmount().compareTo(input.price()) > 0) throw invalid();
        String currency = text(input.currency(), 3).toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) throw invalid();
        String t = tenant(context);
        String sku = text(input.sku(), 80);
        String name = text(input.name(), 200);
        String unit = text(input.unit(), 40);
        if (input.parentId() != null) {
            if (input.parentId().equals(id)) throw invalid();
            Object[] parent = require("SELECT parent_id FROM catalog_product WHERE tenant_id = ? AND id = ? FOR UPDATE",
                    t, str(input.parentId()));
            if (parent[0] != null) throw conflict("Variant parent must be a root product");
            if (id != null && db.count("SELECT COUNT(*) FROM catalog_product WHERE tenant_id = ? AND parent_id = ?",
                    t, str(id)) > 0) throw conflict("Product already has variants");
        }
        if (id == null) {
            id = id();
            db.update("""
                    INSERT INTO catalog_product
                    (tenant_id, id, category_id, parent_id, sku, name, variant_label, unit_name, price, discount_amount, currency, active)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, t, id.toString(), str(input.categoryId()), str(input.parentId()), sku, name,
                    optional(input.variantLabel(), 200), unit, input.price(), input.discountAmount(), currency, input.active());
        } else {
            if (id.equals(input.parentId())) throw invalid();
            Object[] current = require("SELECT unit_name FROM catalog_product WHERE tenant_id = ? AND id = ? FOR UPDATE", t, id.toString());
            if (!unit.equals(current[0]) && db.count(
                    "SELECT COUNT(*) FROM inventory_balance WHERE tenant_id = ? AND product_id = ?", t, str(id)) > 0)
                throw conflict("Cannot change unit after inventory has been created");
            db.update("""
                    UPDATE catalog_product SET category_id = ?, parent_id = ?, sku = ?, name = ?, variant_label = ?,
                    unit_name = ?, price = ?, discount_amount = ?, currency = ?, active = ? WHERE tenant_id = ? AND id = ?
                    """, str(input.categoryId()), str(input.parentId()), sku, name, optional(input.variantLabel(), 200),
                    unit, input.price(), input.discountAmount(), currency, input.active(), t, id.toString());
        }
        return id;
    }

    public UUID warehouse(TenantContext context, String name) {
        permit(context, "inventory.manage");
        UUID id = id();
        db.update("INSERT INTO inventory_warehouse (tenant_id, id, name) VALUES (?, ?, ?)",
                tenant(context), id.toString(), text(name, 200));
        return id;
    }

    public UUID location(TenantContext context, UUID warehouse, String name) {
        permit(context, "inventory.manage");
        String t = tenant(context);
        require("SELECT id FROM inventory_warehouse WHERE tenant_id = ? AND id = ?", t, str(warehouse));
        UUID id = id();
        db.update("INSERT INTO inventory_location (tenant_id, warehouse_id, id, name) VALUES (?, ?, ?, ?)",
                t, str(warehouse), id.toString(), text(name, 200));
        return id;
    }

    public void minimum(TenantContext context, StockKey key, BigDecimal minimum) {
        permit(context, "inventory.manage");
        if (minimum == null || minimum.signum() < 0 || minimum.scale() > 3
                || minimum.precision() - minimum.scale() > 15) throw invalid();
        String t = tenant(context);
        lockBalance(t, key);
        db.update("""
                UPDATE inventory_balance SET minimum_quantity = ?
                WHERE tenant_id = ? AND warehouse_id = ? AND location_id = ? AND product_id = ?
                """, minimum, t, str(key.warehouseId()), str(key.locationId()), str(key.productId()));
    }

    public void move(TenantContext context, MoveInput input) {
        permit(context, "inventory.manage");
        if (input == null || input.requestId() == null || input.key() == null || input.type() == null) throw invalid();
        BigDecimal amount = quantity(input.quantity(), !"ADJUSTMENT".equals(input.type()));
        String type = input.type();
        if (!List.of("RECEIPT", "ISSUE", "ADJUSTMENT").contains(type)) throw invalid();
        String reason = optional(input.reason(), 500);
        if ("ADJUSTMENT".equals(type) && reason == null) throw invalid();
        String t = tenant(context);
        if (!operation(t, input.requestId(), type + "|" + input.key() + "|" + amount.stripTrailingZeros().toPlainString()
                + "|" + input.referenceId() + "|" + reason)) return;
        BigDecimal delta = "ISSUE".equals(type) ? amount.negate() : amount;
        change(t, context, input.key(), delta, type, input.requestId(), 0, input.referenceId(), reason);
    }

    public void adjust(TenantContext context, StockKey key, BigDecimal delta, UUID request, String reason) {
        permit(context, "inventory.manage");
        quantity(delta, false);
        if (request == null) throw invalid();
        reason = text(reason, 500);
        String t = tenant(context);
        if (!operation(t, request, "ADJUSTMENT|" + key + "|" + delta.stripTrailingZeros().toPlainString() + "|" + reason)) return;
        change(t, context, key, delta, "ADJUSTMENT", request, 0, null, reason);
    }

    public void transfer(TenantContext context, TransferInput input) {
        permit(context, "inventory.manage");
        if (input == null || input.requestId() == null || input.from() == null || input.to() == null
                || input.from().productId() == null || input.from().equals(input.to())
                || !input.from().productId().equals(input.to().productId())) throw invalid();
        BigDecimal amount = quantity(input.quantity(), true);
        String t = tenant(context);
        if (!operation(t, input.requestId(), "TRANSFER|" + input.from() + "|" + input.to() + "|"
                + amount.stripTrailingZeros().toPlainString())) return;
        // ترتیب ثابت قفل‌ها احتمال بن‌بست انتقال‌های معکوس را کاهش می‌دهد.
        List<StockKey> keys = new ArrayList<>(List.of(input.from(), input.to()));
        keys.sort(java.util.Comparator.comparing(StockKey::toString));
        keys.forEach(key -> lockBalance(t, key));
        change(t, context, input.from(), amount.negate(), "TRANSFER_OUT", input.requestId(), 0, null, null);
        change(t, context, input.to(), amount, "TRANSFER_IN", input.requestId(), 1, null, null);
    }

    public List<Map<String, Object>> list(TenantContext context, String resource) {
        boolean catalog = List.of("categories", "products").contains(resource);
        permit(context, catalog ? "commerce.read" : "inventory.read");
        String t = tenant(context);
        return switch (resource) {
            case "categories" -> rows("SELECT id, name FROM catalog_category WHERE tenant_id = ? ORDER BY name",
                    "id name", t);
            case "products" -> rows("""
                    SELECT id, category_id, parent_id, sku, name, variant_label, unit_name, price, discount_amount, currency, active
                    FROM catalog_product WHERE tenant_id = ? ORDER BY sku
                    """, "id categoryId parentId sku name variantLabel unit price discountAmount currency active", t);
            case "warehouses" -> rows("SELECT id, name FROM inventory_warehouse WHERE tenant_id = ? ORDER BY name",
                    "id name", t);
            case "locations" -> rows("SELECT warehouse_id, id, name FROM inventory_location WHERE tenant_id = ? ORDER BY name",
                    "warehouseId id name", t);
            case "balances", "low-stock" -> rows("""
                    SELECT warehouse_id, location_id, product_id, on_hand, reserved, minimum_quantity
                    FROM inventory_balance WHERE tenant_id = ?
                    """ + ("low-stock".equals(resource) ? " AND on_hand - reserved <= minimum_quantity" : "")
                    + " ORDER BY warehouse_id, location_id, product_id",
                    "warehouseId locationId productId onHand reserved minimumQuantity", t);
            case "movements" -> rows("""
                    SELECT id, warehouse_id, location_id, product_id, quantity_delta, movement_type, request_id,
                    actor_id, reference_id, reason, occurred_at FROM inventory_movement
                    WHERE tenant_id = ? ORDER BY occurred_at DESC, id DESC LIMIT 500
                    """, "id warehouseId locationId productId quantityDelta type requestId actorId referenceId reason occurredAt", t);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    /** رزرو چند کالا در تراکنش فراخواننده انجام می‌شود و در صورت کمبود همه تغییرات برمی‌گردند. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void hold(TenantContext context, String sourceType, UUID sourceId, UUID warehouse, UUID location,
            Map<UUID, BigDecimal> items) {
        String t = tenant(context);
        if (sourceId == null || warehouse == null || location == null || items == null || items.isEmpty()) throw invalid();
        List<UUID> products = items.keySet().stream().sorted().toList();
        for (UUID product : products) {
            BigDecimal amount = quantity(items.get(product), true);
            require("SELECT id FROM catalog_product WHERE tenant_id = ? AND id = ? AND active = TRUE", t, str(product));
            StockKey key = new StockKey(warehouse, location, product);
            BigDecimal[] balance = lockBalance(t, key);
            if (balance[0].subtract(balance[1]).compareTo(amount) < 0) throw conflict("Insufficient stock");
            db.update("""
                    UPDATE inventory_balance SET reserved = reserved + ?
                    WHERE tenant_id = ? AND warehouse_id = ? AND location_id = ? AND product_id = ?
                    """, amount, t, str(warehouse), str(location), str(product));
            db.update("""
                    INSERT INTO inventory_reservation
                    (tenant_id, id, source_type, source_id, warehouse_id, location_id, product_id, quantity, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'HELD')
                    """, t, str(id()), sourceType, str(sourceId), str(warehouse), str(location), str(product), amount);
        }
    }

    /** رزرو را آزاد می‌کند یا هنگام تحویل از موجودی واقعی کسر می‌کند. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void settle(TenantContext context, String sourceType, UUID sourceId, boolean consume) {
        String t = tenant(context);
        List<Object[]> holds = db.list("""
                SELECT id, warehouse_id, location_id, product_id, quantity FROM inventory_reservation
                WHERE tenant_id = ? AND source_type = ? AND source_id = ? AND status = 'HELD'
                ORDER BY product_id FOR UPDATE
                """, row -> row, t, sourceType, str(sourceId));
        for (Object[] hold : holds) {
            StockKey key = new StockKey(UUID.fromString((String) hold[1]), UUID.fromString((String) hold[2]),
                    UUID.fromString((String) hold[3]));
            BigDecimal amount = (BigDecimal) hold[4];
            lockBalance(t, key);
            db.update("""
                    UPDATE inventory_balance SET reserved = reserved - ?
                    WHERE tenant_id = ? AND warehouse_id = ? AND location_id = ? AND product_id = ?
                    """, amount, t, str(key.warehouseId()), str(key.locationId()), str(key.productId()));
            if (consume) change(t, context, key, amount.negate(), "CONSUMPTION",
                    UUID.fromString((String) hold[0]), 0, sourceId, sourceType);
            db.update("UPDATE inventory_reservation SET status = ?, settled_at = CURRENT_TIMESTAMP(6) WHERE tenant_id = ? AND id = ?",
                    consume ? "CONSUMED" : "RELEASED", t, hold[0]);
        }
    }

    /** کالای مرجوعی را با شناسه درخواست یکتا به محل سفارش برمی‌گرداند. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void restock(TenantContext context, StockKey key, BigDecimal amount, UUID request, UUID order) {
        quantity(amount, true);
        String t = tenant(context);
        if (!operation(t, request, "RETURN|" + key + "|" + amount.stripTrailingZeros().toPlainString() + "|" + order)) return;
        change(t, context, key, amount, "RETURN", request, 0, order, null);
    }

    /** دریافت یا برگشت خرید را همراه سند مبدأ در تراکنش خرید ثبت می‌کند. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void purchaseMovement(TenantContext context, StockKey key, BigDecimal delta, UUID movementId,
            UUID documentId, boolean receipt) {
        quantity(delta, false);
        if (receipt != (delta.signum() > 0) || movementId == null || documentId == null) throw invalid();
        String type = receipt ? "PURCHASE_RECEIPT" : "PURCHASE_RETURN";
        String t = tenant(context);
        if (!operation(t, movementId, type + "|" + key + "|" + delta.stripTrailingZeros().toPlainString() + "|" + documentId)) return;
        change(t, context, key, delta, type, movementId, 0, documentId, null);
    }

    private boolean operation(String t, UUID request, String fingerprint) {
        int inserted = db.update("""
                INSERT IGNORE INTO inventory_operation (tenant_id, request_id, fingerprint) VALUES (?, ?, ?)
                """, t, request.toString(), fingerprint);
        Object existing = db.scalar("SELECT fingerprint FROM inventory_operation WHERE tenant_id = ? AND request_id = ? FOR UPDATE",
                t, request.toString());
        if (!fingerprint.equals(existing)) throw conflict("Request identifier already used");
        return inserted == 1;
    }

    private BigDecimal[] lockBalance(String t, StockKey key) {
        if (key == null || key.warehouseId() == null || key.locationId() == null || key.productId() == null) throw invalid();
        String w = str(key.warehouseId()), l = str(key.locationId()), p = str(key.productId());
        require("SELECT id FROM inventory_location WHERE tenant_id = ? AND warehouse_id = ? AND id = ?", t, w, l);
        require("SELECT id FROM catalog_product WHERE tenant_id = ? AND id = ?", t, p);
        db.update("""
                INSERT INTO inventory_balance (tenant_id, warehouse_id, location_id, product_id)
                VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE on_hand = on_hand
                """, t, w, l, p);
        Object[] row = require("""
                SELECT on_hand, reserved FROM inventory_balance
                WHERE tenant_id = ? AND warehouse_id = ? AND location_id = ? AND product_id = ? FOR UPDATE
                """, t, w, l, p);
        return new BigDecimal[]{(BigDecimal) row[0], (BigDecimal) row[1]};
    }

    private void change(String t, TenantContext context, StockKey key, BigDecimal delta, String type,
            UUID request, int leg, UUID reference, String reason) {
        BigDecimal[] balance = lockBalance(t, key);
        BigDecimal next = balance[0].add(delta);
        if (next.compareTo(balance[1]) < 0 || next.precision() - next.scale() > 15) throw conflict("Insufficient stock or quantity overflow");
        db.update("""
                UPDATE inventory_balance SET on_hand = ? WHERE tenant_id = ? AND warehouse_id = ? AND location_id = ? AND product_id = ?
                """, next, t, str(key.warehouseId()), str(key.locationId()), str(key.productId()));
        db.update("""
                INSERT INTO inventory_movement
                (tenant_id, id, warehouse_id, location_id, product_id, quantity_delta, movement_type, request_id, leg, actor_id, reference_id, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, t, id().toString(), str(key.warehouseId()), str(key.locationId()), str(key.productId()), delta,
                type, str(request), leg, str(context.actorId()), str(reference), reason);
    }

    private void permit(TenantContext context, String permission) {
        String module = permission.startsWith("commerce.") ? "commerce" : "inventory";
        if (context == null || !authorization.hasTenantWidePermission(context.tenantId(), context.actorId(), module, permission))
            throw new AccessDeniedException("Operation denied");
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
    private static BigDecimal quantity(BigDecimal n, boolean positive) {
        if (n == null || n.signum() == 0 || (positive && n.signum() < 0)
                || n.scale() > 3 || n.precision() - n.scale() > 15) throw invalid();
        return n;
    }
    private static String text(String s, int max) {
        if (s == null || s.isBlank() || s.strip().length() > max) throw invalid();
        return s.strip();
    }
    private static String optional(String s, int max) { return s == null ? null : text(s, max); }
    private static String tenant(TenantContext c) { return c.tenantId().toString(); }
    private static String str(UUID id) { return id == null ? null : id.toString(); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid inventory input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }

    public record ProductInput(UUID categoryId, UUID parentId, String sku, String name, String variantLabel,
            String unit, BigDecimal price, BigDecimal discountAmount, String currency, boolean active) { }
    public record StockKey(UUID warehouseId, UUID locationId, UUID productId) { }
    public record MoveInput(UUID requestId, StockKey key, String type, BigDecimal quantity, UUID referenceId, String reason) { }
    public record TransferInput(UUID requestId, StockKey from, StockKey to, BigDecimal quantity) { }
}
