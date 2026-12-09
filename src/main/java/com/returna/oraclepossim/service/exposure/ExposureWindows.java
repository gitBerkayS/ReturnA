package com.returna.oraclepossim.service.exposure;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Customer exposure uses a rolling 24 hours ending at the evaluation instant, both ends inclusive.
 * Employee exposure uses the calendar day of that instant in the configured zone: the start is
 * inclusive and the next midnight is exclusive.
 *
 * <p>A settled row with no {@code settledAt} is outside every window. Callers must not invent a
 * timestamp from {@code occurredAt}; pre-engine completions are omitted rather than backfilled.
 */
public final class ExposureWindows {

    public static final Duration CUSTOMER_WINDOW = Duration.ofHours(24);

    private ExposureWindows() {
    }

    public static ExposureWindow customer(Instant evaluation) {
        return new ExposureWindow(evaluation.minus(CUSTOMER_WINDOW), evaluation, true);
    }

    public static ExposureWindow employeeDay(Instant evaluation, ZoneId zone) {
        LocalDate day = LocalDate.ofInstant(evaluation, zone);
        Instant start = day.atStartOfDay(zone).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        return new ExposureWindow(start, end, false);
    }

    public record ExposureWindow(Instant start, Instant end, boolean endInclusive) {

        public boolean contains(Instant settledAt) {
            if (settledAt == null || start == null || end == null) {
                return false;
            }
            if (settledAt.isBefore(start)) {
                return false;
            }
            if (endInclusive) {
                return !settledAt.isAfter(end);
            }
            return settledAt.isBefore(end);
        }
    }
}
