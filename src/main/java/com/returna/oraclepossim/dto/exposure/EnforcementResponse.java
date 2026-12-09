package com.returna.oraclepossim.dto.exposure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record EnforcementResponse(
        String code,
        String policyVersion,
        Instant evaluatedAt,
        String currency,
        BigDecimal amount,
        boolean retryable,
        List<Scope> scopes
) {
    public record Scope(
            String type,
            String id,
            BigDecimal exposure,
            BigDecimal limit,
            String currency,
            boolean exceeded,
            Instant windowStart,
            Instant windowEnd,
            boolean windowEndInclusive
    ) {
    }
}
