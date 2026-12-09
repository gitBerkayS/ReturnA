package com.returna.oraclepossim.dto.identity;

import com.returna.oraclepossim.model.activity.ActivityOutcome;

import java.math.BigDecimal;
import java.time.Instant;

public record CustomerActivityResponse(
        String source,
        boolean authoritative,
        String eventId,
        String type,
        Instant occurredAt,
        ActivityOutcome outcome,
        Long returnId,
        Long saleId,
        BigDecimal amount,
        String currency
) {
}
