package com.returna.oraclepossim.service.exposure;

import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExposureMathTest {

    @Test
    void projectsWithScaleTwoAndTreatsTheLimitAsInclusive() {
        assertEquals(0, ExposureMath.project(
                new BigDecimal("0.10"), new BigDecimal("0.20"), new BigDecimal("0.30"))
                .compareTo(new BigDecimal("0.60")));
        assertEquals(0, RefundCalculator.money(new BigDecimal("10.005")).compareTo(new BigDecimal("10.01")));
        assertEquals(0, RefundCalculator.lineAmount(new BigDecimal("0.5"), new BigDecimal("10.01"))
                .compareTo(new BigDecimal("5.01")));
        assertFalse(ExposureMath.exceeds(new BigDecimal("999.99"), new BigDecimal("1000.00")));
        assertFalse(ExposureMath.exceeds(new BigDecimal("1000.00"), new BigDecimal("1000.00")));
        assertTrue(ExposureMath.exceeds(new BigDecimal("1000.01"), new BigDecimal("1000.00")));
        assertFalse(ExposureMath.exceeds(new BigDecimal("2000.00"), new BigDecimal("2000.00")));
        assertTrue(ExposureMath.exceeds(new BigDecimal("2000.01"), new BigDecimal("2000.00")));
    }

    @Test
    void customerWindowIsInclusiveAndDropsANullSettlementTimestamp() {
        Instant evaluation = Instant.parse("2026-12-08T15:00:00Z");
        ExposureWindows.ExposureWindow window = ExposureWindows.customer(evaluation);
        assertTrue(window.contains(evaluation));
        assertTrue(window.contains(evaluation.minus(Duration.ofHours(24))));
        assertFalse(window.contains(evaluation.minus(Duration.ofHours(24)).minusNanos(1)));
        assertFalse(window.contains(evaluation.plusNanos(1)));
        assertFalse(window.contains(null));
        assertTrue(window.endInclusive());
    }

    @Test
    void employeeDayFollowsTheZoneAndExcludesTheNextMidnight() {
        ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
        Instant beforeMidnight = Instant.parse("2026-12-08T07:59:59Z");
        Instant midnight = Instant.parse("2026-12-08T08:00:00Z");
        ExposureWindows.ExposureWindow previous = ExposureWindows.employeeDay(beforeMidnight, losAngeles);
        ExposureWindows.ExposureWindow current = ExposureWindows.employeeDay(midnight, losAngeles);
        assertTrue(previous.contains(beforeMidnight));
        assertFalse(previous.contains(midnight));
        assertTrue(current.contains(midnight));
        assertFalse(current.contains(beforeMidnight));
        assertFalse(current.endInclusive());
        assertFalse(current.contains(null));

        ExposureWindows.ExposureWindow utc = ExposureWindows.employeeDay(
                Instant.parse("2026-12-08T00:00:00Z"), ZoneId.of("UTC"));
        assertTrue(utc.contains(Instant.parse("2026-12-08T00:00:00Z")));
        assertFalse(utc.contains(Instant.parse("2026-12-07T23:59:59Z")));
        assertFalse(utc.contains(Instant.parse("2026-12-09T00:00:00Z")));
    }
}
