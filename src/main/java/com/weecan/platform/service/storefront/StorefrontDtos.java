package com.weecan.platform.service.storefront;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Wire DTOs of the storefront API contract (see docs/BACKEND_API_SPEC.md in the frontend repo). */
public final class StorefrontDtos {
    private StorefrontDtos() { }

    public record ProductSpec(String label, String value) { }

    public record ProductReview(String id, String productId, String authorName, int rating, String comment,
                                Instant createdAt, boolean verifiedPurchase) { }

    public record ReviewInput(String authorName, Integer rating, String comment) { }

    public record Product(String id, String sku, String name, String category, String subtitle, String type,
                          long price, Long oldPrice, String rating, int reviews, String tag, boolean inStock,
                          int stockCount, String image, String visualTone, List<String> variants,
                          List<ProductSpec> specs, List<String> benefits, String description, List<String> gallery) { }

    public record Course(String id, String code, String title, String category, String level, String format,
                         int hours, int lessons, long price, Long oldPrice, String rating, int students,
                         String instructor, String instructorRole, String tag, String image, String coverTone,
                         String nextCohort, String summary, List<String> syllabus, List<String> gallery, Long deposit) { }

    public record Article(String id, String category, String title, String readTime, String date, String excerpt) { }

    public record Testimonial(String id, String name, String role, String organization, String quote) { }

    public record SavedAddress(String id, String label, String recipientName, String phone, String province,
                               String city, String streetAddress, String postalCode, String note, Boolean isDefault) { }

    public record AddressInput(String label, String recipientName, String phone, String province, String city,
                               String streetAddress, String postalCode, String note, Boolean isDefault) { }

    public record ShippingMethod(String id, String code, String title, String description, String etaLabel,
                                 long baseFee, Long freeOver, boolean requiresDateSlot,
                                 List<String> availableTimeSlots) { }

    public record BankDetails(String bankName, String cardNumber, String iban, String accountHolder) { }

    public record PaymentMethod(String id, String code, String title, String description, String badge,
                                BankDetails bankDetails) { }

    public record CouponValidateRequest(String code, Long subtotal) { }

    public record CouponValidation(boolean valid, String code, long discountAmount, boolean freeShipping,
                                   String message) { }

    public record OrderItemInput(String productId, String variant, Integer quantity) { }

    public record QuoteRequest(List<OrderItemInput> items, String shippingMethodId, String couponCode) { }

    public record CheckoutRequest(String requestId, List<OrderItemInput> items, SavedAddress address,
                                  String shippingMethodId, LocalDate requestedDeliveryDate, String timeSlot,
                                  String paymentMethodId, String couponCode, String note) { }

    public record PricingBreakdown(long subtotal, long productSavings, long couponDiscount, long shippingFee,
                                   long taxAmount, long total, String currency, String appliedCoupon) { }

    public record OrderItem(String productId, String name, String category, String variant, long unitPrice,
                            Long oldPrice, int quantity, long lineTotal, String image) { }

    public record OrderTimelineEvent(String id, String status, String title, String description,
                                     Instant occurredAt) { }

    public record PaymentReceipt(String methodCode, String methodTitle, String status, String referenceCode,
                                 String bankTrackingCode, Instant paidAt, long amount) { }

    public record OrderShipping(String methodId, String methodCode, String methodTitle, long fee,
                                LocalDate requestedDate, String timeSlot, String trackingNumber,
                                String carrierName) { }

    public record ReturnRequest(String id, String orderCode, String reason, String description, String status,
                                Instant createdAt) { }

    public record Order(String id, String orderCode, String status, Instant createdAt, Instant updatedAt,
                        List<OrderItem> items, SavedAddress address, OrderShipping shipping,
                        PaymentReceipt payment, PricingBreakdown pricing, String note,
                        List<OrderTimelineEvent> timeline, ReturnRequest returnRequest) { }

    public record CancelRequest(String reason) { }

    public record ReturnInput(String reason, String description) { }

    public record ReturnResult(Order order, ReturnRequest returnRequest) { }

    public record PaymentVerifyRequest(String orderCode, String outcome, String bankTrackingCode) { }

    public record BankReceiptRequest(String bankTrackingCode) { }

    public record PaymentInitiation(String orderCode, String authority, String paymentUrl, long amount,
                                    String currency, boolean simulated) { }

    public record PublicTrack(String orderCode, String status, Instant createdAt, Instant updatedAt,
                              String recipientName, String phone, String province, String city,
                              List<OrderItem> items, long total, String currency, String shippingMethodTitle,
                              String trackingNumber, LocalDate requestedDate, String timeSlot, String carrierName,
                              List<OrderTimelineEvent> timeline) { }

    public record TransitionInput(String status, String note, String trackingNumber) { }
}
