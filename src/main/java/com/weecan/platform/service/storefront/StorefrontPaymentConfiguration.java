package com.weecan.platform.service.storefront;

import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** No transaction can be verified without a configured payment provider. */
@Configuration(proxyBeanMethods = false)
public class StorefrontPaymentConfiguration {

    @Bean
    StorefrontPaymentGateway storefrontPaymentGateway() {
        return new UnavailableGateway();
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
