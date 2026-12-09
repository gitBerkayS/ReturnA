package com.returna.oraclepossim.service.exposure;

import java.math.BigDecimal;
import java.time.Instant;

public record ExposureProjection(
        ScopeProjection customer,
        ScopeProjection employee,
        BigDecimal amount,
        String currency,
        String policyVersion,
        Instant evaluatedAt
) {
    public boolean exceeds() {
        return (customer != null && customer.exceeded()) || (employee != null && employee.exceeded());
    }
}
