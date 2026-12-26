package com.weecan.platform.service.purchasing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PurchasingTotalsTest {
    @Test
    void roundsFractionalQuantityAtLineLevel() {
        assertThat(PurchasingService.lineTotal(new BigDecimal("10.25"), new BigDecimal("1.125")))
                .isEqualByComparingTo("11.53");
    }

    @Test
    void supportsZeroCostItems() {
        assertThat(PurchasingService.lineTotal(BigDecimal.ZERO, new BigDecimal("3")))
                .isEqualByComparingTo("0.00");
    }
}
