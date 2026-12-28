package com.weecan.platform.service.commerce;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** سبد، تصویر ثابت سفارش و چرخه تحویل و مرجوعی کالا را مدیریت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class OrderService {
    private final JpaQueries db;
    private final InventoryService inventory;

    public OrderService(JpaQueries db, InventoryService inventory) {
        this.db = db;
        this.inventory = inventory;
    }

    public void cartItem(TenantContext context, UUID product, BigDecimal quantity) {
        if (product == null || quantity == null || quantity.signum() < 0 || quantity.scale() > 3
                || quantity.precision() - quantity.scale() > 15) throw invalid();
        String t = tenant(context), actor = context.actorId().toString();
        lockCart(t, actor);
        if (quantity.signum() == 0) {
            db.update("DELETE FROM commerce_cart_item WHERE tenant_id = ? AND actor_id = ? AND product_id = ?",
                    t, actor, product.toString());
            return;
        }
        require("SELECT id FROM catalog_product WHERE tenant_id = ? AND id = ? AND active = TRUE", t, product.toString());
        db.update("""
                INSERT INTO commerce_cart_item (tenant_id, actor_id, product_id, quantity) VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE quantity = VALUES(quantity)
                """, t, actor, product.toString(), quantity);
    }

    public List<Map<String, Object>> cart(TenantContext context) {
        return rows("""
                SELECT c.product_id, p.sku, p.name, p.price, p.discount_amount, p.currency, c.quantity
                FROM commerce_cart_item c JOIN catalog_product p ON p.tenant_id = c.tenant_id AND p.id = c.product_id
                WHERE c.tenant_id = ? AND c.actor_id = ? ORDER BY c.product_id
                """, "productId sku name price discountAmount currency quantity", tenant(context), context.actorId().toString());
    }

    public List<Map<String, Object>> customerCart(TenantContext context) {
        requireCustomerCommerce(context);
        return cart(context);
    }

    public void customerCartItem(TenantContext context, UUID product, BigDecimal quantity) {
        requireCustomerCommerce(context);
        cartItem(context, product, quantity);
    }

    public List<Map<String, Object>> customerOrders(TenantContext context) {
        requireCustomerCommerce(context);
        return orders(context);
    }

    public UUID checkout(TenantContext context, Checkout input) {
        if (input == null || input.requestId() == null || input.warehouseId() == null || input.locationId() == null) throw invalid();
        String t = tenant(context), actor = context.actorId().toString();
        lockCart(t, actor);
        List<Object[]> prior = db.list("""
                SELECT id, actor_id, warehouse_id, location_id FROM commerce_order WHERE tenant_id = ? AND request_id = ?
                """, row -> row, t, input.requestId().toString());
        if (!prior.isEmpty()) {
            Object[] row = prior.getFirst();
            if (!actor.equals(row[1]) || !input.warehouseId().toString().equals(row[2])
                    || !input.locationId().toString().equals(row[3])) throw conflict("Request identifier already used");
            return UUID.fromString((String) row[0]);
        }
        List<Object[]> lines = db.list("""
                SELECT p.id, p.sku, p.name, p.variant_label, p.unit_name, p.price, p.discount_amount,
                    p.currency, c.quantity, p.active
                FROM commerce_cart_item c JOIN catalog_product p ON p.tenant_id = c.tenant_id AND p.id = c.product_id
                WHERE c.tenant_id = ? AND c.actor_id = ? ORDER BY c.product_id
                """, row -> row, t, actor);
        if (lines.isEmpty()) throw conflict("Cart is empty");
        String currency = (String) lines.getFirst()[7];
        BigDecimal total = BigDecimal.ZERO;
        Map<UUID, BigDecimal> items = new LinkedHashMap<>();
        for (Object[] line : lines) {
            if (!currency.equals(line[7]) || !Boolean.TRUE.equals(line[9])) throw conflict("Inactive product or mixed currencies");
            BigDecimal amount = (BigDecimal) line[8];
            items.put(UUID.fromString((String) line[0]), amount);
            total = total.add(lineTotal((BigDecimal) line[5], (BigDecimal) line[6], amount));
        }
        if (total.precision() - total.scale() > 17) throw invalid();
        UUID order = id();
        inventory.hold(context, "ORDER", order, input.warehouseId(), input.locationId(), items);
        db.update("""
                INSERT INTO commerce_order (tenant_id, id, actor_id, request_id, warehouse_id, location_id, currency, total, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'RESERVED')
                """, t, order.toString(), actor, input.requestId().toString(), input.warehouseId().toString(),
                input.locationId().toString(), currency, total);
        for (Object[] line : lines) {
            BigDecimal lineTotal = lineTotal((BigDecimal) line[5], (BigDecimal) line[6], (BigDecimal) line[8]);
            db.update("""
                    INSERT INTO commerce_order_line
                    (tenant_id, order_id, product_id, sku, product_name, variant_label, unit_name,
                    unit_price, unit_discount, quantity, line_total) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, t, order.toString(), line[0], line[1], line[2], line[3], line[4], line[5], line[6], line[8], lineTotal);
        }
        db.update("DELETE FROM commerce_cart_item WHERE tenant_id = ? AND actor_id = ?", t, actor);
        event(context, order, "RESERVED", input.requestId());
        return order;
    }

    /** Places the current user's cart at one stock location that can fulfil every line. */
    public UUID customerCheckout(TenantContext context, CustomerCheckout input) {
        if (input == null || input.requestId() == null) throw invalid();
        String customerName = required(input.customerName(), 200);
        String customerPhone = required(input.customerPhone(), 32);
        String deliveryAddress = required(input.deliveryAddress(), 500);
        requireCustomerCommerce(context);
        String t = tenant(context), actor = context.actorId().toString();
        lockCart(t, actor);
        List<Object[]> prior = db.list("SELECT id, actor_id, customer_name, customer_phone, delivery_address FROM commerce_order WHERE tenant_id = ? AND request_id = ?",
                row -> row, t, input.requestId().toString());
        if (!prior.isEmpty()) {
            if (!actor.equals(prior.getFirst()[1])) throw conflict("Request identifier already used");
            if (!customerName.equals(prior.getFirst()[2]) || !customerPhone.equals(prior.getFirst()[3])
                    || !deliveryAddress.equals(prior.getFirst()[4])) throw conflict("Request identifier already used with different delivery details");
            return UUID.fromString((String) prior.getFirst()[0]);
        }
        List<Object[]> locations = db.list("""
                SELECT b.warehouse_id, b.location_id
                FROM commerce_cart_item ci
                JOIN inventory_balance b ON b.tenant_id = ci.tenant_id AND b.product_id = ci.product_id
                WHERE ci.tenant_id = ? AND ci.actor_id = ?
                GROUP BY b.warehouse_id, b.location_id
                HAVING COUNT(DISTINCT b.product_id) = (
                    SELECT COUNT(*) FROM commerce_cart_item WHERE tenant_id = ? AND actor_id = ?
                )
                AND SUM(CASE WHEN b.on_hand - b.reserved < ci.quantity THEN 1 ELSE 0 END) = 0
                ORDER BY b.warehouse_id, b.location_id
                LIMIT 1
                """, row -> row, t, actor, t, actor);
        if (locations.isEmpty()) throw conflict("No single fulfilment location has enough stock for this cart");
        Object[] location = locations.getFirst();
        UUID order = checkout(context, new Checkout(input.requestId(), UUID.fromString((String) location[0]),
                UUID.fromString((String) location[1])));
        db.update("UPDATE commerce_order SET customer_name = ?, customer_phone = ?, delivery_address = ? WHERE tenant_id = ? AND id = ?",
                customerName, customerPhone, deliveryAddress, t, order.toString());
        return order;
    }

    private void requireCustomerCommerce(TenantContext context) {
        if (db.count("SELECT COUNT(*) FROM tenant_module WHERE tenant_id = ? AND module_key = 'commerce' AND enabled = TRUE",
                tenant(context)) == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    public void transition(TenantContext context, UUID order, boolean fulfill) {
        String t = tenant(context);
        Object[] row = require("SELECT status FROM commerce_order WHERE tenant_id = ? AND id = ? FOR UPDATE", t, order.toString());
        String target = fulfill ? "FULFILLED" : "CANCELLED";
        if (target.equals(row[0])) return;
        if (!"RESERVED".equals(row[0])) throw conflict("Order cannot change status");
        inventory.settle(context, "ORDER", order, fulfill);
        db.update("UPDATE commerce_order SET status = ? WHERE tenant_id = ? AND id = ?", target, t, order.toString());
        event(context, order, target, null);
    }

    public void returnItem(TenantContext context, UUID order, ReturnInput input) {
        if (input == null || input.requestId() == null || input.productId() == null || input.quantity() == null
                || input.quantity().signum() <= 0 || input.quantity().scale() > 3
                || input.quantity().precision() - input.quantity().scale() > 15) throw invalid();
        String t = tenant(context), o = order.toString();
        Object[] header = require("SELECT status, warehouse_id, location_id FROM commerce_order WHERE tenant_id = ? AND id = ? FOR UPDATE", t, o);
        List<Object[]> prior = db.list("SELECT order_id, product_id, quantity FROM commerce_return WHERE tenant_id = ? AND request_id = ?",
                row -> row, t, input.requestId().toString());
        if (!prior.isEmpty()) {
            Object[] row = prior.getFirst();
            if (!o.equals(row[0]) || !input.productId().toString().equals(row[1])
                    || input.quantity().compareTo((BigDecimal) row[2]) != 0) throw conflict("Request identifier already used");
            return;
        }
        if (!List.of("FULFILLED", "PARTIALLY_RETURNED").contains(header[0])) throw conflict("Order cannot be returned");
        String p = input.productId().toString();
        Object[] line = require("SELECT quantity, returned_quantity FROM commerce_order_line WHERE tenant_id = ? AND order_id = ? AND product_id = ? FOR UPDATE", t, o, p);
        BigDecimal returned = ((BigDecimal) line[1]).add(input.quantity());
        if (returned.compareTo((BigDecimal) line[0]) > 0) throw conflict("Return exceeds ordered quantity");
        inventory.restock(context, new InventoryService.StockKey(UUID.fromString((String) header[1]),
                UUID.fromString((String) header[2]), input.productId()), input.quantity(), input.requestId(), order);
        db.update("INSERT INTO commerce_return (tenant_id, request_id, order_id, product_id, quantity, actor_id) VALUES (?, ?, ?, ?, ?, ?)",
                t, input.requestId().toString(), o, p, input.quantity(), context.actorId().toString());
        db.update("UPDATE commerce_order_line SET returned_quantity = ? WHERE tenant_id = ? AND order_id = ? AND product_id = ?",
                returned, t, o, p);
        long remaining = db.count("SELECT COUNT(*) FROM commerce_order_line WHERE tenant_id = ? AND order_id = ? AND returned_quantity < quantity", t, o);
        db.update("UPDATE commerce_order SET status = ? WHERE tenant_id = ? AND id = ?",
                remaining == 0 ? "RETURNED" : "PARTIALLY_RETURNED", t, o);
        event(context, order, "ITEM_RETURNED", input.requestId());
    }

    public List<Map<String, Object>> orders(TenantContext context) {
        return rows("""
                SELECT id, actor_id, warehouse_id, location_id, customer_name, customer_phone, delivery_address,
                    currency, total, status, created_at
                FROM commerce_order WHERE tenant_id = ? AND actor_id = ? ORDER BY created_at DESC LIMIT 500
                """, "id actorId warehouseId locationId customerName customerPhone deliveryAddress currency total status createdAt", tenant(context),
                context.actorId().toString());
    }

    public List<Map<String, Object>> allOrders(TenantContext context) {
        return rows("""
                SELECT id, actor_id, warehouse_id, location_id, customer_name, customer_phone, delivery_address,
                    currency, total, status, created_at
                FROM commerce_order WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 500
                """, "id actorId warehouseId locationId customerName customerPhone deliveryAddress currency total status createdAt", tenant(context));
    }

    public List<Map<String, Object>> lines(TenantContext context, UUID order) {
        String t = tenant(context);
        requireOrderAccess(context, t, order);
        return rows("""
                SELECT product_id, sku, product_name, variant_label, unit_name, unit_price, unit_discount,
                    quantity, returned_quantity, line_total FROM commerce_order_line WHERE tenant_id = ? AND order_id = ?
                """, "productId sku name variantLabel unit unitPrice unitDiscount quantity returnedQuantity lineTotal", t, order.toString());
    }

    public List<Map<String, Object>> events(TenantContext context, UUID order) {
        String t = tenant(context);
        requireOrderAccess(context, t, order);
        return rows("""
                SELECT event_type, actor_id, reference_id, occurred_at FROM commerce_order_event
                WHERE tenant_id = ? AND order_id = ? ORDER BY occurred_at, id
                """, "type actorId referenceId occurredAt", t, order.toString());
    }

    private void event(TenantContext context, UUID order, String type, UUID reference) {
        db.update("""
                INSERT INTO commerce_order_event (tenant_id, id, order_id, actor_id, event_type, reference_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """, tenant(context), id().toString(), order.toString(), context.actorId().toString(), type,
                reference == null ? null : reference.toString());
    }

    static BigDecimal lineTotal(BigDecimal price, BigDecimal discount, BigDecimal quantity) {
        return price.subtract(discount).multiply(quantity).setScale(2, RoundingMode.HALF_UP);
    }
    private static String required(String value, int maxLength) {
        if (value == null || value.isBlank() || value.strip().length() > maxLength) throw invalid();
        return value.strip();
    }
    private void lockCart(String t, String actor) {
        db.update("INSERT INTO commerce_cart (tenant_id, actor_id) VALUES (?, ?) ON DUPLICATE KEY UPDATE actor_id = actor_id", t, actor);
        require("SELECT actor_id FROM commerce_cart WHERE tenant_id = ? AND actor_id = ? FOR UPDATE", t, actor);
    }
    private void requireOrderAccess(TenantContext context, String tenantId, UUID orderId) {
        Object[] order = require("SELECT actor_id FROM commerce_order WHERE tenant_id = ? AND id = ?",
                tenantId, orderId.toString());
        if (!context.actorId().toString().equals(order[0])) {
            throw new AccessDeniedException("Operation denied");
        }
    }
    private Object[] require(String sql, Object... args) {
        List<Object[]> result = db.list(sql, row -> row, args);
        if (result.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return result.getFirst();
    }
    private List<Map<String, Object>> rows(String sql, String names, Object... args) {
        String[] keys = names.split(" ");
        return db.list(sql, row -> {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int i = 0; i < keys.length; i++) result.put(keys[i], row[i]);
            return result;
        }, args);
    }
    private static String tenant(TenantContext c) { return c.tenantId().toString(); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid order input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    public record Checkout(UUID requestId, UUID warehouseId, UUID locationId) { }
    public record CustomerCheckout(UUID requestId, String customerName, String customerPhone, String deliveryAddress) { }
    public record ReturnInput(UUID requestId, UUID productId, BigDecimal quantity) { }
}
