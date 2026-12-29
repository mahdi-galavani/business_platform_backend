package com.weecan.platform.service.storefront;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Payment gateway wiring. Simulated payments must be enabled explicitly
 * ({@code platform.storefront.simulated-payments=true}, as in the dev profile); otherwise no payment can be
 * verified and checkout orders stay in PENDING_PAYMENT, which is the safe default.
 */
@Configuration(proxyBeanMethods = false)
public class StorefrontPaymentConfiguration {

    @Bean
    StorefrontPaymentGateway storefrontPaymentGateway(
            @Value("${platform.storefront.simulated-payments:false}") boolean simulated,
            @Value("${platform.storefront.gateway-url:https://simulated.shaparak.local/pay}") String gatewayUrl) {
        if (simulated) return new SimulatedGateway(gatewayUrl);
        return new UnavailableGateway();
    }

    /** Development/staging simulator: deterministic authority, verification always succeeds. */
    static final class SimulatedGateway implements StorefrontPaymentGateway {
        private final String gatewayUrl;

        SimulatedGateway(String gatewayUrl) {
            this.gatewayUrl = gatewayUrl;
        }

        @Override
        public Initiation initiate(UUID tenantId, String orderCode, long amount, String currency) {
            String authority = "SHP-AUTH-" + Long.toString(System.currentTimeMillis(), 36).toUpperCase()
                    + "-" + Integer.toString(Math.abs(orderCode.hashCode() % 10000));
            return new Initiation(authority, gatewayUrl + "?authority=" + authority + "&amount=" + amount, true);
        }

        @Override
        public Verification verify(UUID tenantId, String authority, long amount) {
            String reference = "SHP-" + Long.toString(System.currentTimeMillis(), 10)
                    + Integer.toString(Math.abs((authority + amount).hashCode() % 1000));
            return new Verification(true, reference, true);
        }
    }

    /** Production default until a real PSP adapter is configured: never verifies a payment. */
    static final class UnavailableGateway implements StorefrontPaymentGateway {
        @Override
        public Initiation initiate(UUID tenantId, String orderCode, long amount, String currency) {
            throw new StorefrontException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "PAYMENT_GATEWAY_UNAVAILABLE", "درگاه پرداخت اینترنتی در حال حاضر پیکربندی نشده است.");
        }

        @Override
        public Verification verify(UUID tenantId, String authority, long amount) {
            return new Verification(false, null, false);
        }
    }
}
