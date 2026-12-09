package com.returna.oraclepossim.authorization;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ReturnAuthorizationContext(
        Long returnId,
        Long version,
        Long originalTransactionId,
        Instant saleOccurredAt,
        Instant returnOccurredAt,
        Long customerId,
        String storeId,
        String employeeUsername,
        BigDecimal refundTotal,
        String currency,
        String tenderType,
        List<ReturnLineContext> lines,
        ReturnHistorySnapshot history
) {
}
