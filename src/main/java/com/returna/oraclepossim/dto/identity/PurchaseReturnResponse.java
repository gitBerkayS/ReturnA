package com.returna.oraclepossim.dto.identity;

import com.returna.oraclepossim.model.transaction.TransactionStatus;

import java.math.BigDecimal;

public record PurchaseReturnResponse(
        Long returnId,
        TransactionStatus status,
        BigDecimal quantity,
        boolean reserved
) {
}
