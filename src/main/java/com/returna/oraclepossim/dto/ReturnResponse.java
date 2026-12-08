package com.returna.oraclepossim.dto;

import com.returna.oraclepossim.model.TransactionStatus;
import com.returna.oraclepossim.model.TransactionType;

import java.math.BigDecimal;
import java.util.List;

public record ReturnResponse(
        Long returnId,
        Long originalTransactionId,
        TransactionType type,
        TransactionStatus status,
        BigDecimal refundTotal,
        String currency,
        List<ReturnItemResponse> items,
        TenderResponse tender
) {
}
