package com.weecan.platform.service.academy;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** تبدیل تاریخ جلالی و میلادی برای تقویم آموزشی در بازه سال‌های ۱۲۰۰ تا ۱۶۰۰. */
public final class JalaliCalendar {
    private static final int[] BREAKS = {-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181,
            1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178};
    private JalaliCalendar() { }

    public static LocalDate toGregorian(int year, int month, int day) {
        checkYear(year);
        if (month < 1 || month > 12 || day < 1) throw new IllegalArgumentException("Invalid Jalali date");
        LocalDate start = yearStart(year);
        int length = month <= 6 ? 31 : month <= 11 ? 30
                : (int) ChronoUnit.DAYS.between(start, yearStart(year + 1)) - 336;
        if (day > length) throw new IllegalArgumentException("Invalid Jalali date");
        int offset = month <= 6 ? (month - 1) * 31 : 186 + (month - 7) * 30;
        return start.plusDays(offset + day - 1L);
    }

    public static JalaliDate toJalali(LocalDate date) {
        if (date == null) throw new IllegalArgumentException("Invalid date");
        int year = date.getYear() - 621;
        if (year < 1200 || year > 1601) throw new IllegalArgumentException("Unsupported Jalali year");
        if (date.isBefore(yearStart(year))) year--;
        checkYear(year);
        int offset = (int) ChronoUnit.DAYS.between(yearStart(year), date);
        int month = offset < 186 ? offset / 31 + 1 : (offset - 186) / 30 + 7;
        int day = offset < 186 ? offset % 31 + 1 : (offset - 186) % 30 + 1;
        return new JalaliDate(year, month, day);
    }

    private static void checkYear(int year) {
        if (year < 1200 || year > 1600) throw new IllegalArgumentException("Unsupported Jalali year");
    }

    private static LocalDate yearStart(int year) {
        int gregorianYear = year + 621;
        int leapJ = -14;
        int previous = BREAKS[0];
        int jump = 0;
        for (int i = 1; i < BREAKS.length; i++) {
            jump = BREAKS[i] - previous;
            if (year < BREAKS[i]) break;
            leapJ += jump / 33 * 8 + (jump % 33) / 4;
            previous = BREAKS[i];
        }
        int n = year - previous;
        leapJ += n / 33 * 8 + (n % 33 + 3) / 4;
        if (jump % 33 == 4 && jump - n == 4) leapJ++;
        int leapG = gregorianYear / 4 - ((gregorianYear / 100 + 1) * 3) / 4 - 150;
        return LocalDate.of(gregorianYear, 3, 20 + leapJ - leapG);
    }

    public record JalaliDate(int year, int month, int day) { }
}
