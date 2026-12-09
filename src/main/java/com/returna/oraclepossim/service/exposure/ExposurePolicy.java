package com.returna.oraclepossim.service.exposure;

import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Simulator ceilings for {@code returna-exposure-v1}. They are not measured fraud thresholds.
 * A change to either amount is a policy change and should ship with a new policy version.
 */
@Component
public class ExposurePolicy {

    public static final String DEFAULT_VERSION = "returna-exposure-v1";

    private final String version;
    private final BigDecimal customerLimit;
    private final BigDecimal employeeLimit;
    private final String currency;

    public ExposurePolicy(
            @Value("${possim.exposure.policy-version:returna-exposure-v1}") String version,
            @Value("${possim.exposure.customer-limit:1000.00}") String customerLimit,
            @Value("${possim.exposure.employee-limit:2000.00}") String employeeLimit,
            @Value("${possim.currency:CAD}") String currency) {
        if (version == null || version.isBlank()) {
            throw new IllegalStateException("possim.exposure.policy-version is required");
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalStateException("possim.currency is required");
        }
        this.version = version.trim();
        this.customerLimit = requireLimit(customerLimit, "possim.exposure.customer-limit");
        this.employeeLimit = requireLimit(employeeLimit, "possim.exposure.employee-limit");
        this.currency = currency.trim();
    }

    private static BigDecimal requireLimit(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalStateException(name + " must be a decimal amount", ex);
        }
        if (parsed.signum() < 0) {
            throw new IllegalStateException(name + " cannot be negative");
        }
        return RefundCalculator.money(parsed);
    }

    public String version() {
        return version;
    }

    public BigDecimal customerLimit() {
        return customerLimit;
    }

    public BigDecimal employeeLimit() {
        return employeeLimit;
    }

    public String currency() {
        return currency;
    }
}
