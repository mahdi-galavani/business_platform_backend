package com.weecan.platform.service.purchasing;

import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.service.access.AuthorizationService;
import com.weecan.platform.service.commerce.InventoryService;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.dao.JpaQueries;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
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

/** تأمین‌کننده، درخواست، سفارش، دریافت و فاکتور خرید را در محدوده سازمان مدیریت می‌کند. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class PurchasingService {
    private final JpaQueries db;
    private final InventoryService inventory;
    private final AuthorizationService authorization;

    public PurchasingService(JpaQueries db, InventoryService inventory, AuthorizationService authorization) {
        this.db = db;
        this.inventory = inventory;
        this.authorization = authorization;
    }

    public UUID supplier(TenantContext context, UUID id, SupplierInput input) {
        permit(context, true);
        if (input == null) throw invalid();
        String t = tenant(context), name = text(input.name(), 200), terms = optional(input.paymentTerms(), 500);
        if (id == null) {
            id = id();
            db.update("INSERT INTO purchase_supplier (tenant_id, id, partner_id, name, payment_terms, active) VALUES (?, ?, ?, ?, ?, ?)",
                    t, str(id), str(input.partnerId()), name, terms, input.active());
        } else {
            require("SELECT id FROM purchase_supplier WHERE tenant_id = ? AND id = ? FOR UPDATE", t, str(id));
            db.update("UPDATE purchase_supplier SET partner_id = ?, name = ?, payment_terms = ?, active = ? WHERE tenant_id = ? AND id = ?",
                    str(input.partnerId()), name, terms, input.active(), t, str(id));
        }
        event(context, id, "SUPPLIER_SAVED");
        return id;
    }

    public UUID request(TenantContext context, RequestInput input) {
        permit(context, true);
        if (input == null) throw invalid();
        Map<UUID, BigDecimal> items = quantities(input.items());
        String t = tenant(context);
        UUID result = id();
        db.update("INSERT INTO purchase_request (tenant_id, id, status, reason, actor_id) VALUES (?, ?, 'OPEN', ?, ?)",
                t, str(result), optional(input.reason(), 500), str(context.actorId()));
        for (var item : items.entrySet()) {
            product(t, item.getKey());
            db.update("INSERT INTO purchase_request_line (tenant_id, request_id, product_id, quantity) VALUES (?, ?, ?, ?)",
                    t, str(result), str(item.getKey()), item.getValue());
        }
        event(context, result, "REQUEST_CREATED");
        return result;
    }

    public void cancelRequest(TenantContext context, UUID request) {
        permit(context, true);
        String t = tenant(context);
        String status = (String) require("SELECT status FROM purchase_request WHERE tenant_id = ? AND id = ? FOR UPDATE", t, str(request))[0];
        if ("CANCELLED".equals(status)) return;
        if (!"OPEN".equals(status)) throw conflict("Request is already ordered");
        db.update("UPDATE purchase_request SET status = 'CANCELLED' WHERE tenant_id = ? AND id = ?", t, str(request));
        event(context, request, "REQUEST_CANCELLED");
    }

    public UUID order(TenantContext context, OrderInput input) {
        permit(context, true);
        if (input == null || input.supplierId() == null || input.lines() == null || input.lines().isEmpty()
                || input.lines().size() > 30) throw invalid();
        String t = tenant(context), currency = currency(input.currency());
        Object[] supplier = require("SELECT name, payment_terms, active FROM purchase_supplier WHERE tenant_id = ? AND id = ?",
                t, str(input.supplierId()));
        if (!Boolean.TRUE.equals(supplier[2])) throw conflict("Supplier is inactive");
        Map<UUID, OrderLine> lines = new LinkedHashMap<>();
        for (OrderLine line : input.lines()) {
            if (line == null || line.productId() == null || lines.putIfAbsent(line.productId(), line) != null) throw invalid();
            quantity(line.quantity());
            money(line.unitPrice());
        }
        if (input.requestId() != null) {
            Object[] request = require("SELECT status FROM purchase_request WHERE tenant_id = ? AND id = ? FOR UPDATE",
                    t, str(input.requestId()));
            if (!"OPEN".equals(request[0])) throw conflict("Request is not open");
            Map<UUID, BigDecimal> requested = new LinkedHashMap<>();
            db.list("SELECT product_id, quantity FROM purchase_request_line WHERE tenant_id = ? AND request_id = ?",
                    row -> { requested.put(UUID.fromString((String) row[0]), (BigDecimal) row[1]); return true; }, t, str(input.requestId()));
            if (requested.size() != lines.size() || requested.entrySet().stream().anyMatch(e ->
                    !lines.containsKey(e.getKey()) || lines.get(e.getKey()).quantity().compareTo(e.getValue()) != 0))
                throw conflict("Order must match the request quantities");
        }
        UUID result = id();
        db.update("""
                INSERT INTO purchase_order (tenant_id, id, supplier_id, request_id, supplier_name, payment_terms, currency, status, actor_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?)
                """, t, str(result), str(input.supplierId()), str(input.requestId()), supplier[0], supplier[1], currency, str(context.actorId()));
        for (OrderLine line : lines.values()) {
            Object[] p = product(t, line.productId());
            db.update("""
                    INSERT INTO purchase_order_line (tenant_id, order_id, product_id, sku, product_name, unit_name, quantity, unit_price)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, t, str(result), str(line.productId()), p[0], p[1], p[2], line.quantity(), line.unitPrice());
        }
        if (input.requestId() != null) {
            db.update("UPDATE purchase_request SET status = 'ORDERED' WHERE tenant_id = ? AND id = ?", t, str(input.requestId()));
            event(context, input.requestId(), "REQUEST_ORDERED");
        }
        event(context, result, "ORDER_CREATED");
        return result;
    }

    public void transition(TenantContext context, UUID order, boolean approve) {
        permit(context, true);
        String t = tenant(context);
        Object[] header = lockOrder(t, order);
        String status = (String) header[0], target = approve ? "OPEN" : "CANCELLED";
        if (target.equals(status)) return;
        if (approve ? !"DRAFT".equals(status) : !List.of("DRAFT", "OPEN", "PARTIALLY_RECEIVED").contains(status))
            throw conflict("Order cannot change status");
        db.update("UPDATE purchase_order SET status = ? WHERE tenant_id = ? AND id = ?", target, t, str(order));
        event(context, order, approve ? "ORDER_APPROVED" : "ORDER_CANCELLED");
    }

    public UUID receive(TenantContext context, UUID order, ReceiptInput input) {
        permit(context, true);
        if (input == null || input.requestId() == null || input.warehouseId() == null || input.locationId() == null) throw invalid();
        Map<UUID, BigDecimal> items = quantities(input.items());
        String t = tenant(context);
        Object[] header = lockOrder(t, order);
        String fingerprint = str(order) + "|" + str(input.warehouseId()) + "|" + str(input.locationId()) + "|" + fingerprint(items);
        List<Object[]> prior = db.list("SELECT id, fingerprint FROM purchase_receipt WHERE tenant_id = ? AND request_id = ?",
                row -> row, t, str(input.requestId()));
        if (!prior.isEmpty()) {
            if (!fingerprint.equals(prior.getFirst()[1])) throw conflict("Request identifier already used");
            return UUID.fromString((String) prior.getFirst()[0]);
        }
        if (!List.of("OPEN", "PARTIALLY_RECEIVED").contains(header[0])) throw conflict("Order is not open for receiving");
        UUID receipt = id();
        db.update("""
                INSERT INTO purchase_receipt (tenant_id, id, request_id, order_id, warehouse_id, location_id, actor_id, fingerprint)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, t, str(receipt), str(input.requestId()), str(order), str(input.warehouseId()), str(input.locationId()),
                str(context.actorId()), fingerprint);
        for (var item : items.entrySet()) {
            UUID product = item.getKey();
            BigDecimal amount = item.getValue();
            Object[] line = orderLine(t, order, product);
            BigDecimal received = ((BigDecimal) line[1]).add(amount);
            if (received.compareTo((BigDecimal) line[0]) > 0) throw conflict("Receipt exceeds ordered quantity");
            inventory.purchaseMovement(context, new InventoryService.StockKey(input.warehouseId(), input.locationId(), product),
                    amount, id(), receipt, true);
            db.update("INSERT INTO purchase_receipt_line (tenant_id, receipt_id, product_id, quantity) VALUES (?, ?, ?, ?)",
                    t, str(receipt), str(product), amount);
            db.update("UPDATE purchase_order_line SET received_quantity = ? WHERE tenant_id = ? AND order_id = ? AND product_id = ?",
                    received, t, str(order), str(product));
        }
        long remaining = db.count("SELECT COUNT(*) FROM purchase_order_line WHERE tenant_id = ? AND order_id = ? AND received_quantity < quantity",
                t, str(order));
        db.update("UPDATE purchase_order SET status = ? WHERE tenant_id = ? AND id = ?",
                remaining == 0 ? "RECEIVED" : "PARTIALLY_RECEIVED", t, str(order));
        event(context, receipt, "GOODS_RECEIVED");
        return receipt;
    }

    public UUID returnGoods(TenantContext context, UUID receipt, ReturnInput input) {
        permit(context, true);
        if (input == null || input.requestId() == null || input.productId() == null) throw invalid();
        BigDecimal amount = quantity(input.quantity());
        String reason = text(input.reason(), 500), t = tenant(context);
        Object[] header = require("SELECT order_id, warehouse_id, location_id FROM purchase_receipt WHERE tenant_id = ? AND id = ?",
                t, str(receipt));
        UUID order = UUID.fromString((String) header[0]);
        lockOrder(t, order);
        List<Object[]> prior = db.list("SELECT id, receipt_id, product_id, quantity, reason FROM purchase_return WHERE tenant_id = ? AND request_id = ?",
                row -> row, t, str(input.requestId()));
        if (!prior.isEmpty()) {
            Object[] row = prior.getFirst();
            if (!str(receipt).equals(row[1]) || !str(input.productId()).equals(row[2])
                    || amount.compareTo((BigDecimal) row[3]) != 0 || !reason.equals(row[4])) throw conflict("Request identifier already used");
            return UUID.fromString((String) row[0]);
        }
        Object[] receiptLine = require("SELECT quantity, returned_quantity FROM purchase_receipt_line WHERE tenant_id = ? AND receipt_id = ? AND product_id = ?",
                t, str(receipt), str(input.productId()));
        BigDecimal returned = ((BigDecimal) receiptLine[1]).add(amount);
        if (returned.compareTo((BigDecimal) receiptLine[0]) > 0) throw conflict("Return exceeds receipt quantity");
        Object[] line = orderLine(t, order, input.productId());
        BigDecimal orderReturned = ((BigDecimal) line[2]).add(amount);
        if (orderReturned.add((BigDecimal) line[3]).compareTo((BigDecimal) line[1]) > 0)
            throw conflict("Invoiced quantities require a credit note");
        UUID result = id();
        inventory.purchaseMovement(context, new InventoryService.StockKey(UUID.fromString((String) header[1]),
                UUID.fromString((String) header[2]), input.productId()), amount.negate(), id(), result, false);
        db.update("INSERT INTO purchase_return (tenant_id, id, request_id, receipt_id, product_id, quantity, reason, actor_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                t, str(result), str(input.requestId()), str(receipt), str(input.productId()), amount, reason, str(context.actorId()));
        db.update("UPDATE purchase_receipt_line SET returned_quantity = ? WHERE tenant_id = ? AND receipt_id = ? AND product_id = ?",
                returned, t, str(receipt), str(input.productId()));
        db.update("UPDATE purchase_order_line SET returned_quantity = ? WHERE tenant_id = ? AND order_id = ? AND product_id = ?",
                orderReturned, t, str(order), str(input.productId()));
        event(context, result, "GOODS_RETURNED");
        return result;
    }

    public UUID invoice(TenantContext context, UUID order, InvoiceInput input) {
        permit(context, true);
        if (input == null || input.date() == null || input.lines() == null || input.lines().isEmpty() || input.lines().size() > 30)
            throw invalid();
        String number = text(input.number(), 100), t = tenant(context);
        BigDecimal costs = money(input.extraCost());
        Object[] header = lockOrder(t, order);
        UUID supplier = UUID.fromString((String) header[1]);
        String currency = (String) header[2];
        if (db.count("SELECT COUNT(*) FROM purchase_invoice WHERE tenant_id = ? AND supplier_id = ? AND invoice_number = ?",
                t, str(supplier), number) > 0) throw conflict("Supplier invoice already recorded");
        Map<UUID, InvoiceLine> lines = new LinkedHashMap<>();
        BigDecimal total = costs;
        boolean variance = false;
        for (InvoiceLine item : input.lines()) {
            if (item == null || item.productId() == null || lines.putIfAbsent(item.productId(), item) != null) throw invalid();
            BigDecimal amount = quantity(item.quantity()), price = money(item.unitPrice());
            Object[] line = orderLine(t, order, item.productId());
            BigDecimal available = ((BigDecimal) line[1]).subtract((BigDecimal) line[2]).subtract((BigDecimal) line[3]);
            if (amount.compareTo(available) > 0) throw conflict("Invoice exceeds net received quantity");
            variance |= price.compareTo((BigDecimal) line[4]) != 0;
            total = total.add(lineTotal(price, amount));
        }
        money(total);
        UUID result = id();
        db.update("""
                INSERT INTO purchase_invoice (tenant_id, id, order_id, supplier_id, invoice_number, invoice_date, currency,
                extra_cost, total, status, actor_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, t, str(result), str(order), str(supplier), number, Date.valueOf(input.date()), currency, costs, total,
                variance ? "PRICE_VARIANCE" : "MATCHED", str(context.actorId()));
        for (InvoiceLine item : lines.values()) {
            Object[] line = orderLine(t, order, item.productId());
            db.update("INSERT INTO purchase_invoice_line (tenant_id, invoice_id, product_id, quantity, unit_price, line_total) VALUES (?, ?, ?, ?, ?, ?)",
                    t, str(result), str(item.productId()), item.quantity(), item.unitPrice(), lineTotal(item.unitPrice(), item.quantity()));
            db.update("UPDATE purchase_order_line SET invoiced_quantity = ? WHERE tenant_id = ? AND order_id = ? AND product_id = ?",
                    ((BigDecimal) line[3]).add(item.quantity()), t, str(order), str(item.productId()));
        }
        event(context, result, variance ? "INVOICE_PRICE_VARIANCE" : "INVOICE_MATCHED");
        return result;
    }

    public List<Map<String, Object>> list(TenantContext context, String resource, UUID parent) {
        permit(context, false);
        String t = tenant(context);
        return switch (resource) {
            case "suppliers" -> rows("SELECT id, partner_id, name, payment_terms, active FROM purchase_supplier WHERE tenant_id = ? ORDER BY name",
                    "id partnerId name paymentTerms active", t);
            case "requests" -> rows("SELECT id, status, reason, actor_id, created_at FROM purchase_request WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 500",
                    "id status reason actorId createdAt", t);
            case "request-lines" -> rows("SELECT product_id, quantity FROM purchase_request_line WHERE tenant_id = ? AND request_id = ? ORDER BY product_id",
                    "productId quantity", t, parent(parent));
            case "orders" -> rows("""
                    SELECT id, supplier_id, request_id, supplier_name, payment_terms, currency, status, actor_id, created_at
                    FROM purchase_order WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 500
                    """, "id supplierId requestId supplierName paymentTerms currency status actorId createdAt", t);
            case "order-lines" -> rows("""
                    SELECT product_id, sku, product_name, unit_name, quantity, unit_price, received_quantity,
                    returned_quantity, invoiced_quantity FROM purchase_order_line WHERE tenant_id = ? AND order_id = ? ORDER BY product_id
                    """, "productId sku name unit quantity unitPrice receivedQuantity returnedQuantity invoicedQuantity", t, parent(parent));
            case "receipts" -> rows("""
                    SELECT id, order_id, warehouse_id, location_id, actor_id, created_at FROM purchase_receipt
                    WHERE tenant_id = ? AND order_id = ? ORDER BY created_at, id
                    """, "id orderId warehouseId locationId actorId createdAt", t, parent(parent));
            case "receipt-lines" -> rows("SELECT product_id, quantity, returned_quantity FROM purchase_receipt_line WHERE tenant_id = ? AND receipt_id = ?",
                    "productId quantity returnedQuantity", t, parent(parent));
            case "returns" -> rows("""
                    SELECT id, product_id, quantity, reason, actor_id, created_at FROM purchase_return
                    WHERE tenant_id = ? AND receipt_id = ? ORDER BY created_at, id
                    """, "id productId quantity reason actorId createdAt", t, parent(parent));
            case "invoices" -> rows("""
                    SELECT id, supplier_id, invoice_number, invoice_date, currency, extra_cost, total, status, actor_id
                    FROM purchase_invoice WHERE tenant_id = ? AND order_id = ? ORDER BY created_at, id
                    """, "id supplierId number date currency extraCost total status actorId", t, parent(parent));
            case "invoice-lines" -> rows("SELECT product_id, quantity, unit_price, line_total FROM purchase_invoice_line WHERE tenant_id = ? AND invoice_id = ?",
                    "productId quantity unitPrice lineTotal", t, parent(parent));
            case "events" -> rows("SELECT event_type, actor_id, occurred_at FROM purchase_event WHERE tenant_id = ? AND resource_id = ? ORDER BY occurred_at, id",
                    "type actorId occurredAt", t, parent(parent));
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    private Object[] lockOrder(String t, UUID order) {
        return require("SELECT status, supplier_id, currency FROM purchase_order WHERE tenant_id = ? AND id = ? FOR UPDATE",
                t, parent(order));
    }
    private Object[] orderLine(String t, UUID order, UUID product) {
        return require("""
                SELECT quantity, received_quantity, returned_quantity, invoiced_quantity, unit_price
                FROM purchase_order_line WHERE tenant_id = ? AND order_id = ? AND product_id = ?
                """, t, parent(order), parent(product));
    }
    private Object[] product(String t, UUID product) {
        return require("SELECT sku, name, unit_name FROM catalog_product WHERE tenant_id = ? AND id = ? AND active = TRUE",
                t, parent(product));
    }
    private void event(TenantContext context, UUID resource, String type) {
        db.update("INSERT INTO purchase_event (tenant_id, id, resource_id, event_type, actor_id) VALUES (?, ?, ?, ?, ?)",
                tenant(context), str(id()), str(resource), type, str(context.actorId()));
    }
    private void permit(TenantContext context, boolean write) {
        if (context == null || !authorization.hasTenantWidePermission(context.tenantId(), context.actorId(),
                "purchasing", write ? "purchasing.manage" : "purchasing.read")) throw new AccessDeniedException("Operation denied");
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
    private static Map<UUID, BigDecimal> quantities(List<Item> input) {
        if (input == null || input.isEmpty() || input.size() > 30) throw invalid();
        Map<UUID, BigDecimal> unsorted = new LinkedHashMap<>();
        for (Item item : input) {
            if (item == null || item.productId() == null || unsorted.putIfAbsent(item.productId(), quantity(item.quantity())) != null)
                throw invalid();
        }
        Map<UUID, BigDecimal> sorted = new LinkedHashMap<>();
        unsorted.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted;
    }
    private static String fingerprint(Map<UUID, BigDecimal> items) {
        StringBuilder result = new StringBuilder();
        items.forEach((id, qty) -> result.append(id).append(':').append(qty.stripTrailingZeros().toPlainString()).append('|'));
        return result.toString();
    }
    private static BigDecimal quantity(BigDecimal n) {
        if (n == null || n.signum() <= 0 || n.scale() > 3 || n.precision() - n.scale() > 15) throw invalid();
        return n;
    }
    private static BigDecimal money(BigDecimal n) {
        if (n == null || n.signum() < 0 || n.scale() > 2 || n.precision() - n.scale() > 17) throw invalid();
        return n.setScale(2);
    }
    static BigDecimal lineTotal(BigDecimal price, BigDecimal quantity) {
        return price.multiply(quantity).setScale(2, RoundingMode.HALF_UP);
    }
    private static String currency(String value) {
        String c = text(value, 3).toUpperCase(Locale.ROOT);
        if (!c.matches("[A-Z]{3}")) throw invalid();
        return c;
    }
    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw invalid();
        return value.strip();
    }
    private static String optional(String value, int max) { return value == null ? null : text(value, max); }
    private static String tenant(TenantContext context) { return context.tenantId().toString(); }
    private static String str(UUID id) { return id == null ? null : id.toString(); }
    private static String parent(UUID id) { if (id == null) throw invalid(); return id.toString(); }
    private static UUID id() { return UuidCreator.getTimeOrderedEpoch(); }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid purchasing input"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }

    public record SupplierInput(UUID partnerId, String name, String paymentTerms, boolean active) { }
    public record Item(UUID productId, BigDecimal quantity) { }
    public record RequestInput(String reason, List<Item> items) { }
    public record OrderLine(UUID productId, BigDecimal quantity, BigDecimal unitPrice) { }
    public record OrderInput(UUID supplierId, UUID requestId, String currency, List<OrderLine> lines) { }
    public record ReceiptInput(UUID requestId, UUID warehouseId, UUID locationId, List<Item> items) { }
    public record ReturnInput(UUID requestId, UUID productId, BigDecimal quantity, String reason) { }
    public record InvoiceLine(UUID productId, BigDecimal quantity, BigDecimal unitPrice) { }
    public record InvoiceInput(String number, LocalDate date, BigDecimal extraCost, List<InvoiceLine> lines) { }
}
