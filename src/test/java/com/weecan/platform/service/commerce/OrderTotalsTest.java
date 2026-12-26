package com.weecan.platform.service.commerce;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class OrderTotalsTest {
    @Test
    void appliesUnitDiscountBeforeRoundingLineTotal() {
        assertThat(OrderService.lineTotal(new BigDecimal("12.50"), new BigDecimal("2.25"), new BigDecimal("1.125")))
                .isEqualByComparingTo("11.53");
    }

    @Test
    void handlesFullyDiscountedProducts() {
        assertThat(OrderService.lineTotal(new BigDecimal("10.00"), new BigDecimal("10.00"), new BigDecimal("3")))
                .isEqualByComparingTo("0.00");
    }
}
