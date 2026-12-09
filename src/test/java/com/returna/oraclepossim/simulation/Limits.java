package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.service.returns.RefundCalculator;

import java.math.BigDecimal;
import java.time.Duration;

/** Ceilings and grant bounds for one simulation run. Defaults match the application properties. */
public record Limits(
        BigDecimal customerLimit,
        BigDecimal employeeLimit,
        Duration grantTtl,
        BigDecimal grantMax
) {
    public Limits {
        customerLimit = RefundCalculator.money(customerLimit);
        employeeLimit = RefundCalculator.money(employeeLimit);
        grantMax = RefundCalculator.money(grantMax);
        if (grantTtl == null || grantTtl.isZero() || grantTtl.isNegative()) {
            throw new IllegalArgumentException("grant ttl must be positive");
        }
    }

    public static Limits defaults() {
        return new Limits(
                new BigDecimal("1000.00"),
                new BigDecimal("2000.00"),
                Duration.ofMinutes(30),
                new BigDecimal("2000.00"));
    }

    public Limits withCeilings(BigDecimal customer, BigDecimal employee) {
        return new Limits(customer, employee, grantTtl, grantMax);
    }
}
