package com.weecan.platform.service.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ReportPeriodTest {
    @Test
    void defaultsToThirtyInclusiveUtcDays() {
        var period = ReportPeriod.resolve(null, null, LocalDate.of(2026, 12, 24));
        assertThat(period.from()).isEqualTo(LocalDate.of(2026, 11, 25));
        assertThat(period.start().toInstant()).isEqualTo(Instant.parse("2026-11-25T00:00:00Z"));
        assertThat(period.endExclusive().toInstant()).isEqualTo(Instant.parse("2026-12-25T00:00:00Z"));
    }

    @Test
    void acceptsLeapYearAndRejectsInvalidRanges() {
        assertThat(ReportPeriod.resolve(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31),
                LocalDate.of(2026, 1, 1)).to()).isEqualTo(LocalDate.of(2024, 12, 31));
        assertThatThrownBy(() -> ReportPeriod.resolve(LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1),
                LocalDate.now())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> ReportPeriod.resolve(LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 1),
                LocalDate.now())).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsDatesOutsideSupportedRangeBeforeCalculatingDefaults() {
        assertThatThrownBy(() -> ReportPeriod.resolve(null, LocalDate.MIN, LocalDate.now()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> ReportPeriod.resolve(null, LocalDate.MAX, LocalDate.now()))
                .isInstanceOf(ResponseStatusException.class);
    }
}
