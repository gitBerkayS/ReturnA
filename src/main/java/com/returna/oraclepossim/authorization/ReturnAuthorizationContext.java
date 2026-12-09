package com.returna.oraclepossim.authorization;

import java.math.BigDecimal;
import java.util.List;

public record ReturnAuthorizationContext(
        Long returnId,
        Long version,
        Long originalTransactionId,
        String employeeUsername,
        BigDecimal refundTotal,
        String currency,
        String tenderType,
        List<ReturnLineContext> lines
) {
}
