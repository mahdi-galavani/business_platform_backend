package com.weecan.platform.service.storefront;

import static com.weecan.platform.service.storefront.StorefrontDtos.BankReceiptRequest;
import static com.weecan.platform.service.storefront.StorefrontDtos.CancelRequest;
import static com.weecan.platform.service.storefront.StorefrontDtos.CheckoutRequest;
import static com.weecan.platform.service.storefront.StorefrontDtos.CouponValidateRequest;
import static com.weecan.platform.service.storefront.StorefrontDtos.CouponValidation;
import static com.weecan.platform.service.storefront.StorefrontDtos.Order;
import static com.weecan.platform.service.storefront.StorefrontDtos.OrderItem;
import static com.weecan.platform.service.storefront.StorefrontDtos.OrderItemInput;
import static com.weecan.platform.service.storefront.StorefrontDtos.OrderShipping;
import static com.weecan.platform.service.storefront.StorefrontDtos.OrderTimelineEvent;
import static com.weecan.platform.service.storefront.StorefrontDtos.PaymentInitiation;
import static com.weecan.platform.service.storefront.StorefrontDtos.PaymentReceipt;
import static com.weecan.platform.service.storefront.StorefrontDtos.PaymentVerifyRequest;
import static com.weecan.platform.service.storefront.StorefrontDtos.PricingBreakdown;
import static com.weecan.platform.service.storefront.StorefrontDtos.PublicTrack;
import static com.weecan.platform.service.storefront.StorefrontDtos.QuoteRequest;
import static com.weecan.platform.service.storefront.StorefrontDtos.ReturnInput;
import static com.weecan.platform.service.storefront.StorefrontDtos.ReturnRequest;
import static com.weecan.platform.service.storefront.StorefrontDtos.ReturnResult;
import static com.weecan.platform.service.storefront.StorefrontDtos.SavedAddress;
import static com.weecan.platform.service.storefront.StorefrontDtos.TransitionInput;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.github.f4b6a3.uuid.UuidCreator;
import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.academy.JalaliCalendar;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Server-side pricing, checkout, payments and order lifecycle for the storefront contract. */
@Service
public class StorefrontOrderService {
    private static final String CURRENCY = "IRT";
    private static final BigDecimal VAT_RATE = new BigDecimal("0.10");
    private static final ZoneId TEHRAN = ZoneId.of("Asia/Tehran");
    private static final Set<String> ORDER_STATUSES = Set.of("PENDING_PAYMENT", "AWAITING_VERIFICATION", "PAID",
            "PREPARING", "SHIPPED", "DELIVERED", "CANCELLED", "RETURN_REQUESTED", "RETURNED");
    private static final Set<String> CANCELLABLE = Set.of("PENDING_PAYMENT", "AWAITING_VERIFICATION", "PAID", "PREPARING");
    private static final int MAX_LINES = 50;

    private static final String ORDER_COLUMNS = """
            SELECT id, request_id, order_code, user_id, status, shipping_method_id, shipping_method_code,
                   shipping_method_title, requested_delivery_date, time_slot, tracking_number, carrier_name,
                   payment_method_id, payment_method_code, payment_method_title,
                   CAST(address_snapshot_json AS CHAR) AS address_json,
                   subtotal, product_savings, coupon_code, coupon_discount, shipping_fee, tax_amount, total,
                   currency, note, delivered_at, created_at, updated_at
            FROM storefront_order
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final StorefrontCatalogService catalog;
    private final StorefrontPaymentGateway gateway;
    private final SecureRandom random = new SecureRandom();

    public StorefrontOrderService(JdbcTemplate jdbc, ObjectMapper json, @org.springframework.beans.factory.annotation.Qualifier("transactionManager") PlatformTransactionManager manager,
            StorefrontCatalogService catalog, StorefrontPaymentGateway gateway) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = new TransactionTemplate(manager);
        this.catalog = catalog;
        this.gateway = gateway;
    }

    // ================================================================== coupons & quote

    public CouponValidation validateCoupon(TenantContext context, CouponValidateRequest request) {
        String tenant = tenant(context);
        catalog.requireModule(tenant, StorefrontCatalogService.MODULE_COMMERCE);
        String raw = request == null ? null : request.code();
        String code = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) {
            return new CouponValidation(false, "", 0, false, "کد تخفیفی وارد نشده است.");
        }
        long subtotal = request.subtotal() == null ? 0 : Math.max(0, request.subtotal());
        CouponEval eval = evaluateCoupon(tenant, code, subtotal, false);
        return new CouponValidation(eval.valid(), eval.code(), eval.discount(), eval.freeShipping(), eval.message());
    }

    public PricingBreakdown quote(TenantContext context, QuoteRequest request) {
        String tenant = tenant(context);
        catalog.requireModule(tenant, StorefrontCatalogService.MODULE_COMMERCE);
        if (request == null) throw StorefrontException.badRequest("INVALID_REQUEST", "درخواست معتبر نیست.");
        if (request.items() == null || request.items().isEmpty()) {
            return new PricingBreakdown(0, 0, 0, 0, 0, 0, CURRENCY, null);
        }
        List<Line> lines = buildLines(request.items(), loadProducts(tenant, productIds(request.items()), false));
        ShippingRow shipping = request.shippingMethodId() == null || request.shippingMethodId().isBlank()
                ? null : requireShipping(tenant, request.shippingMethodId());
        return price(tenant, lines, shipping, request.couponCode(), false, false);
    }

    // ================================================================== checkout

    public Order checkout(TenantContext context, CheckoutRequest request, String idempotencyHeader) {
        String tenant = tenant(context);
        String actor = actor(context);
        if (request == null) throw StorefrontException.badRequest("INVALID_REQUEST", "درخواست معتبر نیست.");
        String requestId = firstNonBlank(request.requestId(), idempotencyHeader);
        if (requestId == null || requestId.length() > 128) {
            throw StorefrontException.badRequest("REQUEST_ID_REQUIRED", "شناسه درخواست (requestId) الزامی است.");
        }
        OrderRow existing = findOrderByRequestId(tenant, requestId);
        if (existing != null) return replay(existing, actor);
        try {
            return Objects.requireNonNull(tx.execute(status -> doCheckout(context, request, requestId)));
        } catch (DuplicateKeyException concurrent) {
            OrderRow winner = findOrderByRequestId(tenant, requestId);
            if (winner != null) return replay(winner, actor);
            throw concurrent;
        }
    }

    private Order replay(OrderRow existing, String actor) {
        if (!existing.userId().equals(actor)) {
            throw StorefrontException.conflict("REQUEST_ID_CONFLICT", "این شناسه درخواست قبلاً برای سفارش دیگری استفاده شده است.");
        }
        return assemble(existing.tenantId(), existing);
    }

    private Order doCheckout(TenantContext context, CheckoutRequest request, String requestId) {
        String tenant = tenant(context);
        String actor = actor(context);
        catalog.requireModule(tenant, StorefrontCatalogService.MODULE_COMMERCE);
        if (request.items() == null || request.items().isEmpty()) {
            throw StorefrontException.badRequest("EMPTY_CART", "سبد خرید خالی است.");
        }
        List<Line> lines = buildLines(request.items(), loadProducts(tenant, productIds(request.items()), true));
        ShippingRow shipping = request.shippingMethodId() == null || request.shippingMethodId().isBlank()
                ? null : requireShipping(tenant, request.shippingMethodId());
        if (shipping == null) {
            throw StorefrontException.badRequest("SHIPPING_METHOD_REQUIRED", "انتخاب روش ارسال الزامی است.");
        }
        PaymentMethodRow payment = requirePaymentMethod(tenant, request.paymentMethodId());

        LocalDate requestedDate = request.requestedDeliveryDate();
        String timeSlot = trimToNull(request.timeSlot());
        if (shipping.requiresDateSlot()) {
            if (requestedDate == null) {
                throw StorefrontException.badRequest("DELIVERY_DATE_REQUIRED", "انتخاب تاریخ تحویل برای این روش ارسال الزامی است.");
            }
            if (requestedDate.isBefore(LocalDate.now(TEHRAN))) {
                throw StorefrontException.badRequest("DELIVERY_DATE_INVALID", "تاریخ تحویل نمی‌تواند در گذشته باشد.");
            }
            if (timeSlot == null || (!shipping.timeSlots().isEmpty() && !shipping.timeSlots().contains(timeSlot))) {
                throw StorefrontException.badRequest("TIME_SLOT_INVALID", "بازه زمانی انتخاب‌شده برای این روش ارسال معتبر نیست.");
            }
        } else {
            requestedDate = null;
            timeSlot = null;
        }

        StorefrontAccountService.ValidAddress validAddress = StorefrontAccountService.validate(request.address());
        String addressId = request.address().id() == null ? null : trimToNull(request.address().id());
        if (addressId != null && addressId.length() > 64) {
            throw StorefrontException.badRequest("INVALID_ADDRESS", "شناسه نشانی معتبر نیست.");
        }
        SavedAddress snapshot = new SavedAddress(addressId, validAddress.label(), validAddress.recipientName(),
                validAddress.phone(), validAddress.province(), validAddress.city(), validAddress.streetAddress(),
                validAddress.postalCode(), validAddress.note(), Boolean.TRUE.equals(request.address().isDefault()));
        String note = optionalNote(request.note());

        PricingBreakdown pricing = price(tenant, lines, shipping, request.couponCode(), true, true);

        // Atomic stock decrement: never oversell even under concurrent checkouts.
        for (Line line : lines) {
            int updated = jdbc.update("""
                    UPDATE storefront_product
                    SET stock_count = stock_count - ?, in_stock = (stock_count > 0)
                    WHERE tenant_id = ? AND id = ? AND active = TRUE AND stock_count >= ?
                    """, line.quantity(), tenant, line.product().id(), line.quantity());
            if (updated != 1) {
                ProductRow current = loadProduct(tenant, line.product().id(), false);
                int available = current == null ? 0 : current.stockCount();
                throw StorefrontException.conflict("OUT_OF_STOCK",
                        "موجودی محصول «" + line.product().name() + "» کافی نیست.",
                        Map.of("productId", line.product().id(), "available", available));
            }
        }

        Instant now = Instant.now();
        String orderId = "ord-" + UuidCreator.getTimeOrderedEpoch();
        String orderCode = generateOrderCode(tenant, now);
        String status = "cod".equals(payment.code()) ? "PREPARING" : "PENDING_PAYMENT";

        jdbc.update("""
                INSERT INTO storefront_order (tenant_id, id, request_id, order_code, user_id, status,
                    shipping_method_id, shipping_method_code, shipping_method_title, requested_delivery_date,
                    time_slot, carrier_name, payment_method_id, payment_method_code, payment_method_title,
                    address_snapshot_json, subtotal, product_savings, coupon_code, coupon_discount, shipping_fee,
                    tax_amount, total, currency, note, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, tenant, orderId, requestId, orderCode, actor, status, shipping.id(), shipping.code(),
                shipping.title(), requestedDate == null ? null : java.sql.Date.valueOf(requestedDate), timeSlot,
                shipping.title(), payment.id(), payment.code(), payment.title(), writeJson(snapshot),
                pricing.subtotal(), pricing.productSavings(), pricing.appliedCoupon(), pricing.couponDiscount(),
                pricing.shippingFee(), pricing.taxAmount(), pricing.total(), pricing.currency(), note,
                Timestamp.from(now), Timestamp.from(now));

        int position = 0;
        for (Line line : lines) {
            ProductRow product = line.product();
            jdbc.update("""
                    INSERT INTO storefront_order_item (tenant_id, order_id, product_id, name_snapshot, category,
                        variant, unit_price, old_price, quantity, line_total, image, sort_order)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, tenant, orderId, product.id(), product.name(), product.category(), line.variant(),
                    product.price(), product.oldPrice(), line.quantity(), product.price() * line.quantity(),
                    product.image(), position++);
        }

        addTimeline(tenant, orderId, status, "ثبت سفارش", "cod".equals(payment.code())
                ? "سفارش با روش پرداخت در محل ثبت و برای آماده‌سازی ارسال شد."
                : "سفارش ثبت شد و منتظر تکمیل فرایند پرداخت است.", now);
        addTransaction(tenant, orderId, payment.code(), "PENDING", pricing.total(), null, null, null, null, now);
        if (pricing.appliedCoupon() != null) {
            jdbc.update("UPDATE storefront_coupon SET used_count = used_count + 1 WHERE tenant_id = ? AND code = ?",
                    tenant, pricing.appliedCoupon());
        }
        return assemble(tenant, requireOrderById(tenant, orderId, false));
    }

    // ================================================================== customer order queries

    public List<Order> listOrders(TenantContext context) {
        String tenant = tenant(context);
        String actor = actor(context);
        List<OrderRow> rows = jdbc.query(ORDER_COLUMNS
                + " WHERE tenant_id = ? AND user_id = ? ORDER BY created_at DESC, id DESC LIMIT 200",
                (rs, row) -> mapOrderRow(rs, tenant), tenant, actor);
        return rows.stream().map(row -> assemble(tenant, row)).toList();
    }

    public Order getOrder(TenantContext context, String orderCode) {
        String tenant = tenant(context);
        OrderRow row = requireOwnedOrder(tenant, actor(context), orderCode, false);
        return assemble(tenant, row);
    }

    public PublicTrack trackOrder(String slugHint, String orderCode) {
        String tenant = catalog.defaultTenantId(slugHint);
        OrderRow row = findOrderByCode(tenant, orderCode, false);
        if (row == null) throw orderNotFound();
        SavedAddress address = readJson(row.addressJson(), SavedAddress.class);
        List<OrderItem> items = loadItems(tenant, row.id());
        return new PublicTrack(row.orderCode(), row.status(), row.createdAt(), row.updatedAt(),
                maskName(address.recipientName()), maskPhone(address.phone()), address.province(), address.city(),
                items, row.total(), row.currency(), row.shippingMethodTitle(), row.trackingNumber(),
                row.requestedDeliveryDate(), row.timeSlot(), row.carrierName(), loadTimeline(tenant, row.id()));
    }

    // ================================================================== cancel & returns

    public Order cancelOrder(TenantContext context, String orderCode, CancelRequest request) {
        String tenant = tenant(context);
        String actor = actor(context);
        String reason = request == null ? null : trimToNull(request.reason());
        if (reason != null && reason.length() > 300) {
            throw StorefrontException.badRequest("INVALID_CANCEL_REASON", "طول دلیل لغو بیش از حد مجاز است.");
        }
        return Objects.requireNonNull(tx.execute(status -> {
            OrderRow row = requireOwnedOrder(tenant, actor, orderCode, true);
            cancelLocked(tenant, row, "لغو سفارش توسط مشتری", reason == null ? "درخواست لغو ثبت شد." : reason);
            return assemble(tenant, requireOrderById(tenant, row.id(), false));
        }));
    }

    private void cancelLocked(String tenant, OrderRow row, String title, String description) {
        if (!CANCELLABLE.contains(row.status())) {
            throw StorefrontException.conflict("ORDER_NOT_CANCELLABLE",
                    "این سفارش در مرحله‌ای است که امکان لغو ندارد.");
        }
        restock(tenant, row.id());
        if (row.couponCode() != null) {
            jdbc.update("""
                    UPDATE storefront_coupon SET used_count = GREATEST(used_count - 1, 0)
                    WHERE tenant_id = ? AND code = ?
                    """, tenant, row.couponCode());
        }
        Instant now = Instant.now();
        jdbc.update("UPDATE storefront_order SET status = 'CANCELLED', updated_at = ? WHERE tenant_id = ? AND id = ?",
                Timestamp.from(now), tenant, row.id());
        addTimeline(tenant, row.id(), "CANCELLED", title, description, now);
    }

    public ReturnResult submitReturn(TenantContext context, String orderCode, ReturnInput input) {
        String tenant = tenant(context);
        String actor = actor(context);
        if (input == null) throw StorefrontException.badRequest("INVALID_RETURN", "اطلاعات درخواست مرجوعی کامل نیست.");
        String reason = input.reason() == null ? "" : input.reason().strip();
        if (reason.isEmpty() || reason.length() > 160) {
            throw StorefrontException.badRequest("INVALID_RETURN", "ذکر دلیل مرجوعی (حداکثر ۱۶۰ نویسه) الزامی است.");
        }
        String description = input.description() == null ? "" : input.description().strip();
        if (description.length() > 2000) {
            throw StorefrontException.badRequest("INVALID_RETURN", "طول توضیحات مرجوعی بیش از حد مجاز است.");
        }
        return Objects.requireNonNull(tx.execute(status -> {
            OrderRow row = requireOwnedOrder(tenant, actor, orderCode, true);
            if (!"DELIVERED".equals(row.status())) {
                throw StorefrontException.conflict("RETURN_NOT_ALLOWED",
                        "ثبت درخواست مرجوعی فقط برای سفارش‌های تحویل‌شده ممکن است.");
            }
            Instant deliveredAt = row.deliveredAt() == null ? row.updatedAt() : row.deliveredAt();
            if (deliveredAt != null && deliveredAt.isBefore(Instant.now().minus(Duration.ofDays(7)))) {
                throw StorefrontException.conflict("RETURN_WINDOW_EXPIRED",
                        "مهلت ۷ روزه ثبت درخواست مرجوعی به پایان رسیده است.");
            }
            Instant now = Instant.now();
            String returnId = "ret-" + UuidCreator.getTimeOrderedEpoch();
            jdbc.update("""
                    INSERT INTO storefront_return_request (tenant_id, id, order_id, order_code, reason, description,
                        status, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, 'SUBMITTED', ?)
                    """, tenant, returnId, row.id(), row.orderCode(), reason, description, Timestamp.from(now));
            jdbc.update("""
                    UPDATE storefront_order SET status = 'RETURN_REQUESTED', updated_at = ?
                    WHERE tenant_id = ? AND id = ?
                    """, Timestamp.from(now), tenant, row.id());
            addTimeline(tenant, row.id(), "RETURN_REQUESTED", "ثبت درخواست مرجوعی", "دلیل: " + reason, now);
            Order order = assemble(tenant, requireOrderById(tenant, row.id(), false));
            ReturnRequest returnRequest = new ReturnRequest(returnId, row.orderCode(), reason, description,
                    "SUBMITTED", now);
            return new ReturnResult(order, returnRequest);
        }));
    }

    // ================================================================== payments

    public PaymentInitiation initiatePayment(TenantContext context, String orderCode) {
        String tenant = tenant(context);
        String actor = actor(context);
        return Objects.requireNonNull(tx.execute(status -> {
            OrderRow row = requireOwnedOrder(tenant, actor, orderCode, true);
            if (!"PENDING_PAYMENT".equals(row.status())) {
                throw StorefrontException.conflict("INVALID_ORDER_STATE", "این سفارش در وضعیت فعلی قابل پرداخت نیست.");
            }
            if (!"shaparak".equals(row.paymentMethodCode())) {
                throw StorefrontException.badRequest("PAYMENT_NOT_ONLINE",
                        "پرداخت اینترنتی فقط برای روش پرداخت درگاه بانکی ممکن است.");
            }
            StorefrontPaymentGateway.Initiation initiation = gateway.initiate(context.tenantId(), row.orderCode(),
                    row.total(), row.currency());
            addTransaction(tenant, row.id(), "shaparak", "PENDING", row.total(), initiation.authority(), null,
                    "{\"simulated\":" + initiation.simulated() + "}", null, Instant.now());
            return new PaymentInitiation(row.orderCode(), initiation.authority(), initiation.redirectUrl(),
                    row.total(), row.currency(), initiation.simulated());
        }));
    }

    public Order verifyPayment(TenantContext context, PaymentVerifyRequest request) {
        if (request == null || request.orderCode() == null || request.orderCode().isBlank()
                || request.outcome() == null || request.outcome().isBlank()) {
            throw StorefrontException.badRequest("INVALID_REQUEST", "اطلاعات تأیید پرداخت کامل نیست.");
        }
        String outcome = request.outcome().strip().toUpperCase(Locale.ROOT);
        return switch (outcome) {
            case "PAID" -> confirmOnlinePayment(context, request.orderCode());
            case "FAILED" -> recordFailedPayment(context, request.orderCode());
            case "AWAITING_VERIFICATION" -> recordBankReceipt(context, request.orderCode(), request.bankTrackingCode());
            default -> throw StorefrontException.badRequest("INVALID_OUTCOME", "نتیجه پرداخت معتبر نیست.");
        };
    }

    public Order recordBankReceipt(TenantContext context, String orderCode, String bankTrackingCode) {
        String tenant = tenant(context);
        String actor = actor(context);
        String tracking = bankTrackingCode == null ? "" : bankTrackingCode.strip();
        if (tracking.isEmpty() || tracking.length() > 120) {
            throw StorefrontException.badRequest("BANK_TRACKING_REQUIRED", "کد پیگیری واریز (حداکثر ۱۲۰ نویسه) الزامی است.");
        }
        return Objects.requireNonNull(tx.execute(status -> {
            OrderRow row = requireOwnedOrder(tenant, actor, orderCode, true);
            if (!"PENDING_PAYMENT".equals(row.status())) {
                throw StorefrontException.conflict("INVALID_ORDER_STATE", "این سفارش در وضعیت فعلی قابل پرداخت نیست.");
            }
            if (!"card_to_card".equals(row.paymentMethodCode())) {
                throw StorefrontException.badRequest("PAYMENT_METHOD_MISMATCH",
                        "ثبت فیش بانکی فقط برای روش پرداخت کارت‌به‌کارت ممکن است.");
            }
            Instant now = Instant.now();
            addTransaction(tenant, row.id(), "card_to_card", "AWAITING_VERIFICATION", row.total(), null, tracking,
                    null, null, now);
            updateStatus(tenant, row.id(), "AWAITING_VERIFICATION", now);
            addTimeline(tenant, row.id(), "AWAITING_VERIFICATION", "ثبت کد پیگیری کارت‌به‌کارت",
                    "کد پیگیری " + tracking + " ثبت شد و در صف بررسی حسابداری است.", now);
            return assemble(tenant, requireOrderById(tenant, row.id(), false));
        }));
    }

    private Order confirmOnlinePayment(TenantContext context, String orderCode) {
        String tenant = tenant(context);
        String actor = actor(context);
        return Objects.requireNonNull(tx.execute(status -> {
            OrderRow row = requireOwnedOrder(tenant, actor, orderCode, true);
            if (!"PENDING_PAYMENT".equals(row.status())) {
                throw StorefrontException.conflict("INVALID_ORDER_STATE", "این سفارش در وضعیت فعلی قابل پرداخت نیست.");
            }
            if (!"shaparak".equals(row.paymentMethodCode())) {
                throw StorefrontException.badRequest("PAYMENT_METHOD_MISMATCH",
                        "تأیید پرداخت اینترنتی برای این روش پرداخت معتبر نیست.");
            }
            TxRow pending = latestTransaction(tenant, row.id());
            if (pending == null || !"PENDING".equals(pending.status())
                    || pending.referenceCode() == null || pending.referenceCode().isBlank()) {
                throw StorefrontException.conflict("PAYMENT_NOT_INITIATED",
                        "تراکنش پرداخت فعالی برای این سفارش وجود ندارد؛ ابتدا پرداخت را آغاز کنید.");
            }
            StorefrontPaymentGateway.Verification verification = gateway.verify(context.tenantId(),
                    pending.referenceCode(), pending.amount());
            if (!verification.verified()) {
                throw StorefrontException.conflict("PAYMENT_NOT_VERIFIED", "پرداخت از سوی درگاه بانکی تأیید نشد.");
            }
            Instant now = Instant.now();
            String reference = verification.referenceCode() == null || verification.referenceCode().isBlank()
                    ? pending.referenceCode() : verification.referenceCode();
            addTransaction(tenant, row.id(), "shaparak", "PAID", row.total(), reference, null,
                    "{\"simulated\":" + verification.simulated() + "}", now, now);
            updateStatus(tenant, row.id(), "PAID", now);
            addTimeline(tenant, row.id(), "PAID", "پرداخت موفق",
                    "پرداخت اینترنتی با کد پیگیری " + reference + " تأیید شد.", now);
            return assemble(tenant, requireOrderById(tenant, row.id(), false));
        }));
    }

    private Order recordFailedPayment(TenantContext context, String orderCode) {
        String tenant = tenant(context);
        String actor = actor(context);
        return Objects.requireNonNull(tx.execute(status -> {
            OrderRow row = requireOwnedOrder(tenant, actor, orderCode, true);
            if (!"PENDING_PAYMENT".equals(row.status())) {
                throw StorefrontException.conflict("INVALID_ORDER_STATE", "این سفارش در وضعیت فعلی قابل پرداخت نیست.");
            }
            Instant now = Instant.now();
            addTransaction(tenant, row.id(), row.paymentMethodCode(), "FAILED", row.total(), null, null, null, null, now);
            addTimeline(tenant, row.id(), "PENDING_PAYMENT", "تراکنش ناموفق",
                    "پرداخت تکمیل نشد؛ می‌توانید دوباره برای پرداخت اقدام کنید.", now);
            return assemble(tenant, requireOrderById(tenant, row.id(), false));
        }));
    }

    // ================================================================== tenant admin operations

    public List<Order> adminListOrders(TenantContext context, String status) {
        String tenant = tenant(context);
        catalog.requireModule(tenant, StorefrontCatalogService.MODULE_COMMERCE);
        if (status != null && !status.isBlank()) {
            String normalized = status.strip().toUpperCase(Locale.ROOT);
            if (!ORDER_STATUSES.contains(normalized)) {
                throw StorefrontException.badRequest("INVALID_STATUS", "وضعیت سفارش معتبر نیست.");
            }
            return jdbc.query(ORDER_COLUMNS + " WHERE tenant_id = ? AND status = ? ORDER BY created_at DESC, id DESC LIMIT 500",
                            (rs, row) -> mapOrderRow(rs, tenant), tenant, normalized).stream()
                    .map(row -> assemble(tenant, row)).toList();
        }
        return jdbc.query(ORDER_COLUMNS + " WHERE tenant_id = ? ORDER BY created_at DESC, id DESC LIMIT 500",
                        (rs, row) -> mapOrderRow(rs, tenant), tenant).stream()
                .map(row -> assemble(tenant, row)).toList();
    }

    public Order adminGetOrder(TenantContext context, String orderCode) {
        String tenant = tenant(context);
        catalog.requireModule(tenant, StorefrontCatalogService.MODULE_COMMERCE);
        OrderRow row = findOrderByCode(tenant, orderCode, false);
        if (row == null) throw orderNotFound();
        return assemble(tenant, row);
    }

    public Order adminTransition(TenantContext context, String orderCode, TransitionInput input) {
        String tenant = tenant(context);
        catalog.requireModule(tenant, StorefrontCatalogService.MODULE_COMMERCE);
        if (input == null || input.status() == null || input.status().isBlank()) {
            throw StorefrontException.badRequest("INVALID_TRANSITION", "وضعیت مقصد الزامی است.");
        }
        String target = input.status().strip().toUpperCase(Locale.ROOT);
        String note = trimToNull(input.note());
        if (note != null && note.length() > 500) {
            throw StorefrontException.badRequest("INVALID_TRANSITION", "طول توضیحات بیش از حد مجاز است.");
        }
        return Objects.requireNonNull(tx.execute(status -> {
            OrderRow row = findOrderByCode(tenant, orderCode, true);
            if (row == null) throw orderNotFound();
            Instant now = Instant.now();
            switch (target) {
                case "CANCELLED" -> {
                    cancelLocked(tenant, row, "لغو سفارش",
                            note == null ? "سفارش توسط مدیریت لغو شد." : note);
                }
                case "PAID" -> {
                    requireCurrent(row, "AWAITING_VERIFICATION", target);
                    TxRow latest = latestTransaction(tenant, row.id());
                    addTransaction(tenant, row.id(), row.paymentMethodCode(), "PAID", row.total(),
                            latest == null ? null : latest.referenceCode(), latest == null ? null : latest.bankTrackingCode(),
                            null, now, now);
                    updateStatus(tenant, row.id(), "PAID", now);
                    addTimeline(tenant, row.id(), "PAID", "تأیید پرداخت",
                            note == null ? "پرداخت سفارش توسط واحد مالی تأیید شد." : note, now);
                }
                case "PREPARING" -> {
                    requireCurrent(row, "PAID", target);
                    updateStatus(tenant, row.id(), "PREPARING", now);
                    addTimeline(tenant, row.id(), "PREPARING", "آماده‌سازی سفارش",
                            note == null ? "سفارش برای آماده‌سازی و بسته‌بندی تأیید شد." : note, now);
                }
                case "SHIPPED" -> {
                    requireCurrent(row, "PREPARING", target);
                    String tracking = trimToNull(input.trackingNumber());
                    if (tracking != null && tracking.length() > 80) {
                        throw StorefrontException.badRequest("INVALID_TRACKING_NUMBER", "طول کد رهگیری بیش از حد مجاز است.");
                    }
                    jdbc.update("""
                            UPDATE storefront_order SET status = 'SHIPPED', updated_at = ?,
                                tracking_number = COALESCE(?, tracking_number)
                            WHERE tenant_id = ? AND id = ?
                            """, Timestamp.from(now), tracking, tenant, row.id());
                    addTimeline(tenant, row.id(), "SHIPPED", "ارسال سفارش", tracking == null
                            ? (note == null ? "سفارش تحویل پیک / پست شد." : note)
                            : "مرسوله با کد رهگیری " + tracking + " ارسال شد.", now);
                }
                case "DELIVERED" -> {
                    requireCurrent(row, "SHIPPED", target);
                    jdbc.update("""
                            UPDATE storefront_order SET status = 'DELIVERED', delivered_at = ?, updated_at = ?
                            WHERE tenant_id = ? AND id = ?
                            """, Timestamp.from(now), Timestamp.from(now), tenant, row.id());
                    if ("cod".equals(row.paymentMethodCode())) {
                        TxRow latest = latestTransaction(tenant, row.id());
                        if (latest == null || !"PAID".equals(latest.status())) {
                            addTransaction(tenant, row.id(), "cod", "PAID", row.total(), "COD-" + row.orderCode(),
                                    null, null, now, now);
                        }
                    }
                    addTimeline(tenant, row.id(), "DELIVERED", "تحویل به مشتری",
                            note == null ? "سفارش توسط گیرنده تحویل گرفته شد." : note, now);
                }
                case "RETURNED" -> {
                    requireCurrent(row, "RETURN_REQUESTED", target);
                    restock(tenant, row.id());
                    jdbc.update("""
                            UPDATE storefront_return_request SET status = 'REFUNDED'
                            WHERE tenant_id = ? AND order_id = ?
                            """, tenant, row.id());
                    updateStatus(tenant, row.id(), "RETURNED", now);
                    addTimeline(tenant, row.id(), "RETURNED", "تأیید مرجوعی و عودت وجه",
                            note == null ? "درخواست مرجوعی تأیید و مبلغ به مشتری بازگردانده شد." : note, now);
                }
                default -> throw StorefrontException.conflict("INVALID_TRANSITION",
                        "تغییر وضعیت به «" + target + "» از طریق این عملیات مجاز نیست.");
            }
            return assemble(tenant, requireOrderById(tenant, row.id(), false));
        }));
    }

    private static void requireCurrent(OrderRow row, String expected, String target) {
        if (!expected.equals(row.status())) {
            throw StorefrontException.conflict("INVALID_TRANSITION",
                    "تغییر وضعیت از «" + row.status() + "» به «" + target + "» مجاز نیست.");
        }
    }

    // ================================================================== pricing

    private PricingBreakdown price(String tenant, List<Line> lines, ShippingRow shipping, String rawCoupon,
            boolean strictCoupon, boolean lockCoupon) {
        long subtotal = 0;
        long productSavings = 0;
        for (Line line : lines) {
            ProductRow product = line.product();
            subtotal = Math.addExact(subtotal, Math.multiplyExact(product.price(), (long) line.quantity()));
            if (product.oldPrice() != null && product.oldPrice() > product.price()) {
                productSavings = Math.addExact(productSavings,
                        Math.multiplyExact(product.oldPrice() - product.price(), (long) line.quantity()));
            }
        }
        CouponEval coupon = null;
        if (rawCoupon != null && !rawCoupon.isBlank()) {
            coupon = evaluateCoupon(tenant, rawCoupon, subtotal, lockCoupon);
            if (strictCoupon && !coupon.valid()) {
                throw StorefrontException.badRequest(coupon.errorCode(), coupon.message(),
                        Map.of("minSubtotal", coupon.minSubtotal(), "currentSubtotal", subtotal));
            }
        }
        long couponDiscount = coupon != null && coupon.valid() ? Math.min(coupon.discount(), subtotal) : 0;
        boolean freeShipping = coupon != null && coupon.valid() && coupon.freeShipping();
        long shippingFee = 0;
        if (!lines.isEmpty() && shipping != null) {
            boolean waivedByThreshold = shipping.freeOver() != null && subtotal >= shipping.freeOver();
            shippingFee = (waivedByThreshold || freeShipping) ? 0 : shipping.baseFee();
        }
        long taxableBase = Math.max(0, subtotal - couponDiscount);
        long taxAmount = BigDecimal.valueOf(taxableBase).multiply(VAT_RATE).setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        long total = Math.max(0, taxableBase + shippingFee + taxAmount);
        return new PricingBreakdown(subtotal, productSavings, couponDiscount, shippingFee, taxAmount, total, CURRENCY,
                coupon != null && coupon.valid() ? coupon.code() : null);
    }

    private CouponEval evaluateCoupon(String tenant, String rawCode, long subtotal, boolean lockCoupon) {
        String code = rawCode == null ? "" : rawCode.strip().toUpperCase(Locale.ROOT);
        if (code.isEmpty() || code.length() > 40) return invalidCoupon(rawCode, "COUPON_INVALID",
                "کد تخفیف معتبر نیست یا منقضی شده است.", 0);
        List<CouponRow> rows = jdbc.query("""
                SELECT code, title, type, value, min_subtotal, max_discount, usage_limit, used_count, expires_at, active
                FROM storefront_coupon WHERE tenant_id = ? AND code = ?
                """ + (lockCoupon ? " FOR UPDATE" : ""), (rs, row) -> new CouponRow(rs.getString("code"),
                rs.getString("title"), rs.getString("type"), rs.getLong("value"), rs.getLong("min_subtotal"),
                StorefrontCatalogService.nullableLong(rs, "max_discount"),
                rs.getObject("usage_limit") == null ? null : rs.getInt("usage_limit"), rs.getInt("used_count"),
                StorefrontCatalogService.instant(rs.getTimestamp("expires_at")), rs.getBoolean("active")),
                tenant, code);
        if (rows.isEmpty()) return invalidCoupon(code, "COUPON_INVALID", "کد تخفیف معتبر نیست یا منقضی شده است.", 0);
        CouponRow coupon = rows.getFirst();
        if (!coupon.active()) return invalidCoupon(code, "COUPON_INVALID", "کد تخفیف معتبر نیست یا منقضی شده است.", 0);
        if (coupon.expiresAt() != null && !coupon.expiresAt().isAfter(Instant.now())) {
            return invalidCoupon(code, "COUPON_EXPIRED", "کد تخفیف منقضی شده است.", coupon.minSubtotal());
        }
        if (coupon.usageLimit() != null && coupon.usedCount() >= coupon.usageLimit()) {
            return invalidCoupon(code, "COUPON_USAGE_LIMIT", "ظرفیت استفاده از این کد تخفیف تکمیل شده است.", coupon.minSubtotal());
        }
        if (subtotal < coupon.minSubtotal()) {
            return invalidCoupon(code, "COUPON_MIN_NOT_MET",
                    "حداقل مبلغ خرید برای این کد " + formatNumber(coupon.minSubtotal()) + " تومان است.",
                    coupon.minSubtotal());
        }
        return switch (coupon.type()) {
            case "free_shipping" -> new CouponEval(true, code, null, 0, true, coupon.title(), coupon.minSubtotal());
            case "fixed" -> new CouponEval(true, code, null, Math.min(coupon.value(), subtotal), false, coupon.title(),
                    coupon.minSubtotal());
            default -> {
                long computed = BigDecimal.valueOf(subtotal).multiply(BigDecimal.valueOf(coupon.value()))
                        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValueExact();
                long capped = coupon.maxDiscount() == null ? computed : Math.min(computed, coupon.maxDiscount());
                yield new CouponEval(true, code, null, Math.max(0, capped), false, coupon.title(), coupon.minSubtotal());
            }
        };
    }

    private static CouponEval invalidCoupon(String code, String errorCode, String message, long minSubtotal) {
        return new CouponEval(false, code == null ? "" : code.strip().toUpperCase(Locale.ROOT), errorCode, 0, false,
                message, minSubtotal);
    }

    private static String formatNumber(long value) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("fa-IR")).format(value);
    }

    // ================================================================== row loading helpers

    private List<String> productIds(List<OrderItemInput> items) {
        if (items == null || items.isEmpty()) return List.of();
        if (items.size() > MAX_LINES) {
            throw StorefrontException.badRequest("TOO_MANY_ITEMS", "تعداد اقلام سبد خرید بیش از حد مجاز است.");
        }
        List<String> ids = new ArrayList<>();
        for (OrderItemInput item : items) {
            if (item == null || item.productId() == null || item.productId().isBlank() || item.productId().length() > 64) {
                throw StorefrontException.badRequest("INVALID_ITEM", "شناسه محصول در سبد خرید معتبر نیست.");
            }
            ids.add(item.productId().strip());
        }
        return ids.stream().distinct().sorted().toList();
    }

    private List<Line> buildLines(List<OrderItemInput> items, Map<String, ProductRow> products) {
        List<Line> lines = new ArrayList<>();
        for (OrderItemInput item : items) {
            ProductRow product = products.get(item.productId().strip());
            if (product == null) {
                throw StorefrontException.notFound("PRODUCT_NOT_FOUND", "محصول مورد نظر پیدا نشد.");
            }
            if (!product.active()) {
                throw StorefrontException.badRequest("PRODUCT_UNAVAILABLE", "محصول «" + product.name() + "» در حال حاضر قابل سفارش نیست.");
            }
            int quantity = item.quantity() == null ? 0 : item.quantity();
            if (quantity < 1 || quantity > 99) {
                throw StorefrontException.badRequest("INVALID_QUANTITY", "تعداد هر محصول باید بین ۱ تا ۹۹ باشد.");
            }
            String variant = trimToNull(item.variant());
            if (variant != null && variant.length() > 120) {
                throw StorefrontException.badRequest("INVALID_VARIANT", "عنوان تنوع محصول بیش از حد مجاز است.");
            }
            if (variant == null && !product.variants().isEmpty()) variant = product.variants().getFirst();
            lines.add(new Line(product, variant, quantity));
        }
        return lines;
    }

    private Map<String, ProductRow> loadProducts(String tenant, List<String> ids, boolean forUpdate) {
        if (ids.isEmpty()) return Map.of();
        String placeholders = String.join(", ", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(tenant);
        args.addAll(ids);
        List<ProductRow> rows = jdbc.query("""
                SELECT id, sku, name, category, subtitle, type, price, old_price, image, stock_count, in_stock,
                       active, variants_json
                FROM storefront_product WHERE tenant_id = ? AND id IN (""" + placeholders + ") ORDER BY id"
                + (forUpdate ? " FOR UPDATE" : ""), (rs, row) -> mapProductRow(rs, tenant), args.toArray());
        return rows.stream().collect(Collectors.toMap(ProductRow::id, Function.identity(), (a, b) -> a,
                LinkedHashMap::new));
    }

    private ProductRow loadProduct(String tenant, String id, boolean forUpdate) {
        List<ProductRow> rows = jdbc.query("""
                SELECT id, sku, name, category, subtitle, type, price, old_price, image, stock_count, in_stock,
                       active, variants_json
                FROM storefront_product WHERE tenant_id = ? AND id = ?
                """ + (forUpdate ? " FOR UPDATE" : ""), (rs, row) -> mapProductRow(rs, tenant), tenant, id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private ProductRow mapProductRow(ResultSet rs, String tenant) throws SQLException {
        List<String> variants = catalog.readList(rs.getString("variants_json"),
                new tools.jackson.core.type.TypeReference<List<String>>() { });
        return new ProductRow(rs.getString("id"), rs.getString("sku"), rs.getString("name"), rs.getString("category"),
                rs.getString("subtitle"), rs.getString("type"), rs.getLong("price"),
                StorefrontCatalogService.nullableLong(rs, "old_price"), rs.getString("image"),
                rs.getInt("stock_count"), rs.getBoolean("in_stock"), rs.getBoolean("active"), variants);
    }

    private ShippingRow requireShipping(String tenant, String id) {
        if (id == null || id.isBlank() || id.length() > 64) throw shippingUnavailable();
        List<ShippingRow> rows = jdbc.query("""
                SELECT id, code, title, description, eta_label, base_fee, free_over, requires_date_slot,
                       time_slots_json, active
                FROM storefront_shipping_method WHERE tenant_id = ? AND id = ?
                """, (rs, row) -> new ShippingRow(rs.getString("id"), rs.getString("code"), rs.getString("title"),
                rs.getString("description"), rs.getString("eta_label"), rs.getLong("base_fee"),
                StorefrontCatalogService.nullableLong(rs, "free_over"), rs.getBoolean("requires_date_slot"),
                catalog.readList(rs.getString("time_slots_json"),
                        new tools.jackson.core.type.TypeReference<List<String>>() { }),
                rs.getBoolean("active")), tenant, id.strip());
        if (rows.isEmpty() || !rows.getFirst().active()) throw shippingUnavailable();
        return rows.getFirst();
    }

    private PaymentMethodRow requirePaymentMethod(String tenant, String id) {
        if (id == null || id.isBlank() || id.length() > 64) throw paymentUnavailable();
        List<PaymentMethodRow> rows = jdbc.query("""
                SELECT id, code, title, active FROM storefront_payment_method WHERE tenant_id = ? AND id = ?
                """, (rs, row) -> new PaymentMethodRow(rs.getString("id"), rs.getString("code"),
                rs.getString("title"), rs.getBoolean("active")), tenant, id.strip());
        if (rows.isEmpty() || !rows.getFirst().active()
                || !java.util.Set.of("cod", "card_to_card").contains(rows.getFirst().code())) throw paymentUnavailable();
        return rows.getFirst();
    }

    private static StorefrontException shippingUnavailable() {
        return StorefrontException.badRequest("SHIPPING_METHOD_UNAVAILABLE", "روش ارسال انتخاب‌شده معتبر نیست.");
    }

    private static StorefrontException paymentUnavailable() {
        return StorefrontException.badRequest("PAYMENT_METHOD_UNAVAILABLE", "روش پرداخت انتخاب‌شده معتبر نیست.");
    }

    private OrderRow requireOrderById(String tenant, String id, boolean forUpdate) {
        OrderRow row = findOrder(tenant, "id = ?", id, forUpdate);
        if (row == null) throw orderNotFound();
        return row;
    }

    private OrderRow findOrderByRequestId(String tenant, String requestId) {
        return findOrder(tenant, "request_id = ?", requestId, false);
    }

    private OrderRow findByCode(String tenant, String code, boolean forUpdate) {
        return findOrder(tenant, "order_code = ?", code, forUpdate);
    }

    private OrderRow findOrder(String tenant, String condition, String value, boolean forUpdate) {
        List<OrderRow> rows = jdbc.query(ORDER_COLUMNS + " WHERE tenant_id = ? AND " + condition
                        + (forUpdate ? " FOR UPDATE" : ""), (rs, row) -> mapOrderRow(rs, tenant), tenant, value);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private OrderRow requireOwnedOrder(String tenant, String actor, String orderCode, boolean forUpdate) {
        OrderRow row = findOrderByCode(tenant, orderCode, forUpdate);
        if (row == null || !row.userId().equals(actor)) throw orderNotFound();
        return row;
    }

    private OrderRow findOrderByCode(String tenant, String orderCode, boolean forUpdate) {
        String code = orderCode == null ? "" : orderCode.strip().toUpperCase(Locale.ROOT);
        if (code.isEmpty() || code.length() > 40) return null;
        return findByCode(tenant, code, forUpdate);
    }

    private OrderRow mapOrderRow(ResultSet rs, String tenant) throws SQLException {
        Timestamp requestedDate = rs.getTimestamp("requested_delivery_date");
        return new OrderRow(tenant, rs.getString("id"), rs.getString("request_id"), rs.getString("order_code"),
                rs.getString("user_id"), rs.getString("status"), rs.getString("shipping_method_id"),
                rs.getString("shipping_method_code"), rs.getString("shipping_method_title"),
                requestedDate == null ? null : requestedDate.toLocalDateTime().toLocalDate(),
                rs.getString("time_slot"), rs.getString("tracking_number"), rs.getString("carrier_name"),
                rs.getString("payment_method_id"), rs.getString("payment_method_code"),
                rs.getString("payment_method_title"), rs.getString("address_json"), rs.getLong("subtotal"),
                rs.getLong("product_savings"), rs.getString("coupon_code"), rs.getLong("coupon_discount"),
                rs.getLong("shipping_fee"), rs.getLong("tax_amount"), rs.getLong("total"), rs.getString("currency"),
                rs.getString("note"), StorefrontCatalogService.instant(rs.getTimestamp("delivered_at")),
                StorefrontCatalogService.instant(rs.getTimestamp("created_at")),
                StorefrontCatalogService.instant(rs.getTimestamp("updated_at")));
    }

    private Order assemble(String tenant, OrderRow row) {
        SavedAddress address = readJson(row.addressJson(), SavedAddress.class);
        List<OrderItem> items = loadItems(tenant, row.id());
        List<OrderTimelineEvent> timeline = loadTimeline(tenant, row.id());
        TxRow tx = latestTransaction(tenant, row.id());
        PaymentReceipt receipt = tx == null
                ? new PaymentReceipt(row.paymentMethodCode(), row.paymentMethodTitle(), "PENDING", null, null, null,
                row.total())
                : new PaymentReceipt(tx.methodCode(), row.paymentMethodTitle(), tx.status(), tx.referenceCode(),
                tx.bankTrackingCode(), tx.paidAt(), tx.amount());
        OrderShipping shipping = new OrderShipping(row.shippingMethodId(), row.shippingMethodCode(),
                row.shippingMethodTitle(), row.shippingFee(), row.requestedDeliveryDate(), row.timeSlot(),
                row.trackingNumber(), row.carrierName());
        PricingBreakdown pricing = new PricingBreakdown(row.subtotal(), row.productSavings(), row.couponDiscount(),
                row.shippingFee(), row.taxAmount(), row.total(), row.currency(), row.couponCode());
        ReturnRequest returnRequest = loadReturnRequest(tenant, row.id(), row.orderCode());
        return new Order(row.id(), row.orderCode(), row.status(), row.createdAt(), row.updatedAt(), items, address,
                shipping, receipt, pricing, row.note(), timeline, returnRequest);
    }

    private List<OrderItem> loadItems(String tenant, String orderId) {
        return jdbc.query("""
                SELECT product_id, name_snapshot, category, variant, unit_price, old_price, quantity, line_total, image
                FROM storefront_order_item WHERE tenant_id = ? AND order_id = ? ORDER BY sort_order, id
                """, (rs, row) -> new OrderItem(rs.getString("product_id"), rs.getString("name_snapshot"),
                rs.getString("category"), rs.getString("variant"), rs.getLong("unit_price"),
                StorefrontCatalogService.nullableLong(rs, "old_price"), rs.getInt("quantity"),
                rs.getLong("line_total"), rs.getString("image")), tenant, orderId);
    }

    private List<OrderTimelineEvent> loadTimeline(String tenant, String orderId) {
        return jdbc.query("""
                SELECT id, status, title, description, occurred_at FROM storefront_order_timeline_event
                WHERE tenant_id = ? AND order_id = ? ORDER BY occurred_at, id
                """, (rs, row) -> new OrderTimelineEvent(rs.getString("id"), rs.getString("status"),
                rs.getString("title"), rs.getString("description"),
                StorefrontCatalogService.instant(rs.getTimestamp("occurred_at"))), tenant, orderId);
    }

    private TxRow latestTransaction(String tenant, String orderId) {
        List<TxRow> rows = jdbc.query("""
                SELECT id, method_code, status, amount, reference_code, bank_tracking_code, paid_at, created_at
                FROM storefront_payment_transaction WHERE tenant_id = ? AND order_id = ?
                ORDER BY created_at DESC, id DESC LIMIT 1
                """, (rs, row) -> new TxRow(rs.getString("id"), rs.getString("method_code"), rs.getString("status"),
                rs.getLong("amount"), rs.getString("reference_code"), rs.getString("bank_tracking_code"),
                StorefrontCatalogService.instant(rs.getTimestamp("paid_at")),
                StorefrontCatalogService.instant(rs.getTimestamp("created_at"))), tenant, orderId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private ReturnRequest loadReturnRequest(String tenant, String orderId, String orderCode) {
        List<ReturnRequest> rows = jdbc.query("""
                SELECT id, order_code, reason, description, status, created_at
                FROM storefront_return_request WHERE tenant_id = ? AND order_id = ?
                """, (rs, row) -> new ReturnRequest(rs.getString("id"), rs.getString("order_code"),
                rs.getString("reason"), rs.getString("description"), rs.getString("status"),
                StorefrontCatalogService.instant(rs.getTimestamp("created_at"))), tenant, orderId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    // ================================================================== write helpers

    private void updateStatus(String tenant, String orderId, String status, Instant now) {
        jdbc.update("UPDATE storefront_order SET status = ?, updated_at = ? WHERE tenant_id = ? AND id = ?",
                status, Timestamp.from(now), tenant, orderId);
    }

    private void addTimeline(String tenant, String orderId, String status, String title, String description,
            Instant occurredAt) {
        jdbc.update("""
                INSERT INTO storefront_order_timeline_event (tenant_id, id, order_id, status, title, description,
                    occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, tenant, "ev-" + UuidCreator.getTimeOrderedEpoch(), orderId, status, title, description,
                Timestamp.from(occurredAt));
    }

    private void addTransaction(String tenant, String orderId, String methodCode, String status, long amount,
            String referenceCode, String bankTrackingCode, String gatewayPayload, Instant paidAt, Instant createdAt) {
        jdbc.update("""
                INSERT INTO storefront_payment_transaction (tenant_id, id, order_id, method_code, status, amount,
                    reference_code, bank_tracking_code, gateway_payload, paid_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, tenant, "tx-" + UuidCreator.getTimeOrderedEpoch(), orderId, methodCode, status, amount,
                referenceCode, bankTrackingCode, gatewayPayload, paidAt == null ? null : Timestamp.from(paidAt),
                Timestamp.from(createdAt));
    }

    private void restock(String tenant, String orderId) {
        List<Map<String, Object>> items = jdbc.queryForList("""
                SELECT product_id, quantity FROM storefront_order_item WHERE tenant_id = ? AND order_id = ?
                """, tenant, orderId);
        for (Map<String, Object> item : items) {
            jdbc.update("""
                    UPDATE storefront_product SET stock_count = stock_count + ?, in_stock = TRUE
                    WHERE tenant_id = ? AND id = ?
                    """, ((Number) item.get("quantity")).intValue(), tenant, item.get("product_id"));
        }
    }

    private String generateOrderCode(String tenant, Instant now) {
        int year = JalaliCalendar.toJalali(now.atZone(TEHRAN).toLocalDate()).year();
        for (int attempt = 0; attempt < 40; attempt++) {
            int digits = attempt < 25 ? 4 : 6;
            int base = digits == 4 ? 1000 : 100000;
            int bound = digits == 4 ? 9000 : 900000;
            String code = "FDG-" + year + "-" + (base + random.nextInt(bound));
            Integer used = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM storefront_order WHERE tenant_id = ? AND order_code = ?",
                    Integer.class, tenant, code);
            if (used == null || used == 0) return code;
        }
        throw new IllegalStateException("Unable to allocate a unique order code");
    }

    private String writeJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (tools.jackson.core.JacksonException invalid) {
            throw new IllegalStateException("Unable to serialize storefront snapshot", invalid);
        }
    }

    private <T> T readJson(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (tools.jackson.core.JacksonException invalid) {
            throw new IllegalStateException("Invalid storefront snapshot JSON", invalid);
        }
    }

    // ================================================================== misc helpers

    private static String tenant(TenantContext context) {
        return Objects.requireNonNull(context).tenantId().toString();
    }

    private static String actor(TenantContext context) {
        return Objects.requireNonNull(context).actorId().toString();
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) return first.strip();
        if (second != null && !second.isBlank()) return second.strip();
        return null;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String optionalNote(String value) {
        String note = trimToNull(value);
        if (note != null && note.length() > 1000) {
            throw StorefrontException.badRequest("INVALID_NOTE", "طول یادداشت سفارش بیش از حد مجاز است.");
        }
        return note;
    }

    static String maskName(String name) {
        if (name == null || name.isBlank()) return "";
        String[] parts = name.strip().split("\\s+");
        if (parts.length == 1) return parts[0].charAt(0) + "***";
        return parts[0] + " " + parts[1].charAt(0) + ".";
    }

    static String maskPhone(String phone) {
        if (phone == null) return "";
        String digits = phone.strip();
        if (digits.length() < 7) return "***";
        return digits.substring(0, 4) + "***" + digits.substring(digits.length() - 2);
    }

    private static StorefrontException orderNotFound() {
        return StorefrontException.notFound("ORDER_NOT_FOUND", "سفارش مورد نظر پیدا نشد.");
    }

    // ================================================================== rows

    private record ProductRow(String id, String sku, String name, String category, String subtitle, String type,
                              long price, Long oldPrice, String image, int stockCount, boolean inStock,
                              boolean active, List<String> variants) { }

    private record ShippingRow(String id, String code, String title, String description, String etaLabel,
                               long baseFee, Long freeOver, boolean requiresDateSlot, List<String> timeSlots,
                               boolean active) { }

    private record PaymentMethodRow(String id, String code, String title, boolean active) { }

    private record CouponRow(String code, String title, String type, long value, long minSubtotal, Long maxDiscount,
                             Integer usageLimit, int usedCount, Instant expiresAt, boolean active) { }

    private record CouponEval(boolean valid, String code, String errorCode, long discount, boolean freeShipping,
                              String message, long minSubtotal) { }

    private record Line(ProductRow product, String variant, int quantity) { }

    private record TxRow(String id, String methodCode, String status, long amount, String referenceCode,
                         String bankTrackingCode, Instant paidAt, Instant createdAt) { }

    private record OrderRow(String tenantId, String id, String requestId, String orderCode, String userId,
                            String status, String shippingMethodId, String shippingMethodCode,
                            String shippingMethodTitle, LocalDate requestedDeliveryDate, String timeSlot,
                            String trackingNumber, String carrierName, String paymentMethodId,
                            String paymentMethodCode, String paymentMethodTitle, String addressJson, long subtotal,
                            long productSavings, String couponCode, long couponDiscount, long shippingFee,
                            long taxAmount, long total, String currency, String note, Instant deliveredAt,
                            Instant createdAt, Instant updatedAt) { }
}
