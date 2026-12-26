package com.weecan.platform.service.academy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class JalaliCalendarTest {
    @Test
    void convertsNowruzAndLeapDay() {
        assertThat(JalaliCalendar.toGregorian(1403, 1, 1)).isEqualTo(LocalDate.of(2024, 3, 20));
        assertThat(JalaliCalendar.toGregorian(1403, 12, 30)).isEqualTo(LocalDate.of(2025, 3, 20));
        assertThat(JalaliCalendar.toJalali(LocalDate.of(2025, 3, 21)))
                .isEqualTo(new JalaliCalendar.JalaliDate(1404, 1, 1));
        assertThatThrownBy(() -> JalaliCalendar.toGregorian(1404, 12, 30))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
