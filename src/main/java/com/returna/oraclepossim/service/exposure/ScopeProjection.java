package com.returna.oraclepossim.service.exposure;

import java.math.BigDecimal;
import java.time.Instant;

public record ScopeProjection(
        Long subjectId,
        BigDecimal projected,
        BigDecimal limit,
        Instant windowStart,
        Instant windowEnd,
        boolean windowEndInclusive,
        boolean exceeded
) {
}
