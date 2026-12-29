package com.weecan.platform.service.storefront;

import java.util.UUID;

/** Payment gateway boundary for online storefront payments. */
public interface StorefrontPaymentGateway {

    /**
     * Starts a payment session. In simulated environments this returns a fake authority and redirect URL;
     * real implementations must call the PSP (Shaparak / Zarinpal / Sadad / Mellat).
     */
    Initiation initiate(UUID tenantId, String orderCode, long amount, String currency);

    /**
     * Verifies a payment with the PSP. The storefront never trusts a client supplied "PAID" outcome:
     * the order is only marked paid when this method returns {@code verified=true}.
     */
    Verification verify(UUID tenantId, String authority, long amount);

    record Initiation(String authority, String redirectUrl, boolean simulated) { }

    record Verification(boolean verified, String referenceCode, boolean simulated) { }
}
