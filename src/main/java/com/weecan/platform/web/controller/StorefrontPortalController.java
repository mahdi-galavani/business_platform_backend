package com.weecan.platform.web.controller;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.storefront.StorefrontAccountService;
import com.weecan.platform.service.storefront.StorefrontDtos.AddressInput;
import com.weecan.platform.service.storefront.StorefrontDtos.BankReceiptRequest;
import com.weecan.platform.service.storefront.StorefrontDtos.CancelRequest;
import com.weecan.platform.service.storefront.StorefrontDtos.CheckoutRequest;
import com.weecan.platform.service.storefront.StorefrontDtos.CouponValidateRequest;
import com.weecan.platform.service.storefront.StorefrontDtos.CouponValidation;
import com.weecan.platform.service.storefront.StorefrontDtos.Order;
import com.weecan.platform.service.storefront.StorefrontDtos.PaymentInitiation;
import com.weecan.platform.service.storefront.StorefrontDtos.PaymentVerifyRequest;
import com.weecan.platform.service.storefront.StorefrontDtos.PricingBreakdown;
import com.weecan.platform.service.storefront.StorefrontDtos.QuoteRequest;
import com.weecan.platform.service.storefront.StorefrontDtos.ReturnInput;
import com.weecan.platform.service.storefront.StorefrontDtos.ReturnResult;
import com.weecan.platform.service.storefront.StorefrontDtos.SavedAddress;
import com.weecan.platform.service.storefront.StorefrontOrderService;
import com.weecan.platform.service.storefront.StorefrontCatalogService;
import com.weecan.platform.service.storefront.StorefrontDtos;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated customer storefront actions: addresses, coupons, quote, checkout, orders and payments. */
@RestController
@RequestMapping("/api/v1/tenant/portal")
@PreAuthorize("isAuthenticated()")
public class StorefrontPortalController {
    private static final CacheControl NO_STORE = CacheControl.noStore();
    private final StorefrontOrderService orders;
    private final StorefrontAccountService account;

    private final StorefrontCatalogService catalog;

    @GetMapping("/shipping/methods")
    public List<StorefrontDtos.ShippingMethod> shipping(@AuthenticationPrincipal TenantContext context) {
        String tenant = context.tenantId().toString();
        catalog.requireModule(tenant, "commerce");
        return catalog.shippingMethods(tenant);
    }

    @GetMapping("/payments/methods")
    public List<StorefrontDtos.PaymentMethod> payments(@AuthenticationPrincipal TenantContext context) {
        String tenant = context.tenantId().toString();
        catalog.requireModule(tenant, "commerce");
        return catalog.paymentMethods(tenant);
    }

    public StorefrontPortalController(StorefrontOrderService orders, StorefrontAccountService account, StorefrontCatalogService catalog) {
        this.catalog = catalog;
        this.orders = orders;
        this.account = account;
    }

    // ------------------------------------------------------------------ addresses

    @GetMapping("/account/addresses")
    public ResponseEntity<List<SavedAddress>> listAddresses(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(account.listAddresses(context));
    }

    @PostMapping("/account/addresses")
    public ResponseEntity<SavedAddress> createAddress(@AuthenticationPrincipal TenantContext context,
            @RequestBody AddressInput input) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(NO_STORE)
                .body(account.createAddress(context, input));
    }

    @PutMapping("/account/addresses/{addressId}")
    public ResponseEntity<SavedAddress> updateAddress(@AuthenticationPrincipal TenantContext context,
            @PathVariable String addressId, @RequestBody AddressInput input) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(account.updateAddress(context, addressId, input));
    }

    @DeleteMapping("/account/addresses/{addressId}")
    public ResponseEntity<Void> deleteAddress(@AuthenticationPrincipal TenantContext context,
            @PathVariable String addressId) {
        account.deleteAddress(context, addressId);
        return ResponseEntity.noContent().cacheControl(NO_STORE).build();
    }

    // ------------------------------------------------------------------ shop

    @PostMapping("/shop/coupons/validate")
    public ResponseEntity<CouponValidation> validateCoupon(@AuthenticationPrincipal TenantContext context,
            @RequestBody CouponValidateRequest input) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.validateCoupon(context, input));
    }

    @PostMapping("/shop/checkout/quote")
    public ResponseEntity<PricingBreakdown> quote(@AuthenticationPrincipal TenantContext context,
            @RequestBody QuoteRequest input) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.quote(context, input));
    }

    @PostMapping("/shop/checkout")
    public ResponseEntity<Order> checkout(@AuthenticationPrincipal TenantContext context,
            @RequestBody CheckoutRequest input,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(NO_STORE)
                .body(orders.checkout(context, input, idempotencyKey));
    }

    @GetMapping("/shop/orders")
    public ResponseEntity<List<Order>> listOrders(@AuthenticationPrincipal TenantContext context) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.listOrders(context));
    }

    @GetMapping("/shop/orders/{orderCode}")
    public ResponseEntity<Order> getOrder(@AuthenticationPrincipal TenantContext context,
            @PathVariable String orderCode) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.getOrder(context, orderCode));
    }

    @PostMapping("/shop/orders/{orderCode}/cancel")
    public ResponseEntity<Order> cancelOrder(@AuthenticationPrincipal TenantContext context,
            @PathVariable String orderCode, @RequestBody(required = false) CancelRequest input) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.cancelOrder(context, orderCode, input));
    }

    @PostMapping("/shop/orders/{orderCode}/returns")
    public ResponseEntity<ReturnResult> submitReturn(@AuthenticationPrincipal TenantContext context,
            @PathVariable String orderCode, @RequestBody ReturnInput input) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(NO_STORE)
                .body(orders.submitReturn(context, orderCode, input));
    }

    // ------------------------------------------------------------------ payments

    @PostMapping("/payments/{orderCode}/initiate")
    public ResponseEntity<PaymentInitiation> initiatePayment(@AuthenticationPrincipal TenantContext context,
            @PathVariable String orderCode) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.initiatePayment(context, orderCode));
    }

    @PostMapping("/payments/verify")
    public ResponseEntity<Order> verifyPayment(@AuthenticationPrincipal TenantContext context,
            @RequestBody PaymentVerifyRequest input) {
        return ResponseEntity.ok().cacheControl(NO_STORE).body(orders.verifyPayment(context, input));
    }

    @PostMapping("/payments/{orderCode}/bank-receipt")
    public ResponseEntity<Order> bankReceipt(@AuthenticationPrincipal TenantContext context,
            @PathVariable String orderCode, @RequestBody BankReceiptRequest input) {
        return ResponseEntity.ok().cacheControl(NO_STORE)
                .body(orders.recordBankReceipt(context, orderCode, input == null ? null : input.bankTrackingCode()));
    }
}
