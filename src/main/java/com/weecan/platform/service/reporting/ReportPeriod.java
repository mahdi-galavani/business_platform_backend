package com.weecan.platform.service.reporting;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** بازه گزارش را با مرزهای روز در UTC مشخص می‌کند. */
record ReportPeriod(LocalDate from, LocalDate to) {
    static ReportPeriod resolve(LocalDate from, LocalDate to, LocalDate today) {
        if (to == null) to = today;
        if (to.isBefore(LocalDate.of(1000, 1, 30)) || to.isAfter(LocalDate.of(9998, 12, 31)))
            throw invalid();
        if (from == null) from = to.minusDays(29);
        if (from.isBefore(LocalDate.of(1000, 1, 1)) || to.isBefore(from)
                || ChronoUnit.DAYS.between(from, to) > 365) throw invalid();
        return new ReportPeriod(from, to);
    }

    Timestamp start() { return Timestamp.from(from.atStartOfDay(ZoneOffset.UTC).toInstant()); }
    Timestamp endExclusive() { return Timestamp.from(to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()); }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid report period");
    }
}
